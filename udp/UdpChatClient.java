package udp;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

/**
 * UDP-based chat client with a Swing GUI.
 * Registers with UdpChatServer via datagrams, displays broadcast messages,
 * and only enables sending messages when at least one other client is connected.
 */
public class UdpChatClient extends JFrame {

    private static final int BUFFER_SIZE = 4096;

    private final JTextField hostField = new JTextField("127.0.0.1", 11);
    private final JTextField portField = new JTextField("6000", 5);
    private final JTextField nameField = new JTextField("User", 9);
    private final JButton connectButton = new JButton("Connect");

    private final JLabel statusLabel = new JLabel("Disconnected");
    private final JTextArea chatArea = new JTextArea();
    private final JTextField messageField = new JTextField();
    private final JButton sendButton = new JButton("Send");

    private volatile DatagramSocket socket;
    private volatile InetAddress serverAddress;
    private volatile int serverPort;
    private volatile boolean connected = false;
    private volatile int peerCount = 0;

    public UdpChatClient() {
        super("UDP Chat Client");
        initUI();
    }

    private void initUI() {
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                disconnect(true);
                dispose();
                System.exit(0);
            }
        });

        setSize(560, 440);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(8, 8));

        // Top connection bar
        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        topPanel.add(new JLabel("Host:"));
        topPanel.add(hostField);
        topPanel.add(new JLabel("Port:"));
        topPanel.add(portField);
        topPanel.add(new JLabel("Name:"));
        topPanel.add(nameField);
        topPanel.add(connectButton);

        JPanel northContainer = new JPanel(new BorderLayout());
        northContainer.setBorder(new EmptyBorder(4, 6, 0, 6));
        northContainer.add(topPanel, BorderLayout.NORTH);
        statusLabel.setBorder(new EmptyBorder(2, 6, 4, 6));
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.ITALIC));
        northContainer.add(statusLabel, BorderLayout.SOUTH);
        add(northContainer, BorderLayout.NORTH);

        // Center chat history
        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        JScrollPane scrollPane = new JScrollPane(chatArea);
        scrollPane.setBorder(new EmptyBorder(0, 8, 0, 8));
        add(scrollPane, BorderLayout.CENTER);

        // Bottom message input bar
        JPanel bottomPanel = new JPanel(new BorderLayout(6, 6));
        bottomPanel.setBorder(new EmptyBorder(0, 8, 8, 8));
        bottomPanel.add(messageField, BorderLayout.CENTER);
        bottomPanel.add(sendButton, BorderLayout.EAST);
        add(bottomPanel, BorderLayout.SOUTH);

        updateInputState();

        connectButton.addActionListener(e -> {
            if (connected) {
                disconnect(true);
            } else {
                connect();
            }
        });

        sendButton.addActionListener(e -> sendMessage());
        messageField.addActionListener(e -> sendMessage());
    }

    private void connect() {
        String host = hostField.getText().trim();
        String name = nameField.getText().trim();
        if (host.isEmpty() || name.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Host and Name cannot be empty.",
                    "Input Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Please enter a valid port (1-65535).",
                    "Invalid Port", JOptionPane.ERROR_MESSAGE);
            return;
        }

        try {
            serverAddress = InetAddress.getByName(host);
            serverPort = port;
            socket = new DatagramSocket();
            connected = true;

            sendDatagram("JOIN:" + name);

            setTitle("UDP Chat Client - " + name);
            hostField.setEnabled(false);
            portField.setEnabled(false);
            nameField.setEnabled(false);
            connectButton.setText("Disconnect");
            updateInputState();

            Thread receiveThread = new Thread(this::receiveLoop, "UDP-Client-Reader");
            receiveThread.setDaemon(true);
            receiveThread.start();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Failed to initialize UDP client: " + ex.getMessage(),
                    "Connection Error", JOptionPane.ERROR_MESSAGE);
            disconnect(false);
        }
    }

    private void receiveLoop() {
        byte[] buffer = new byte[BUFFER_SIZE];
        while (connected) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                String line = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8).trim();

                if (line.startsWith("CHAT:")) {
                    appendChat(line.substring(5));
                } else if (line.startsWith("INFO:")) {
                    appendChat(line.substring(5));
                } else if (line.startsWith("COUNT:")) {
                    try {
                        peerCount = Integer.parseInt(line.substring(6).trim());
                    } catch (NumberFormatException ignored) {
                    }
                    SwingUtilities.invokeLater(this::updateInputState);
                }
            } catch (IOException ex) {
                if (connected) {
                    appendChat("[System] Receive error: " + ex.getMessage());
                }
                break;
            }
        }
    }

    private void disconnect(boolean notifyServer) {
        if (notifyServer && connected) {
            sendDatagram("LEAVE");
        }
        connected = false;
        peerCount = 0;

        if (socket != null && !socket.isClosed()) {
            socket.close();
        }

        SwingUtilities.invokeLater(() -> {
            hostField.setEnabled(true);
            portField.setEnabled(true);
            nameField.setEnabled(true);
            connectButton.setText("Connect");
            updateInputState();
        });
    }

    private void sendMessage() {
        if (!connected || peerCount <= 1) {
            return;
        }
        String text = messageField.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        sendDatagram("MSG:" + text);
        messageField.setText("");
        messageField.requestFocusInWindow();
    }

    private void sendDatagram(String payload) {
        if (socket == null || socket.isClosed()) {
            return;
        }
        byte[] data = payload.getBytes(StandardCharsets.UTF_8);
        DatagramPacket packet = new DatagramPacket(data, data.length, serverAddress, serverPort);
        try {
            socket.send(packet);
        } catch (IOException ex) {
            appendChat("[System] Failed to send packet: " + ex.getMessage());
        }
    }

    private void updateInputState() {
        boolean canSend = connected && peerCount > 1;
        messageField.setEnabled(canSend);
        sendButton.setEnabled(canSend);

        if (!connected) {
            statusLabel.setText("Disconnected");
        } else if (peerCount <= 1) {
            statusLabel.setText("Connected (1 client online) - Waiting for other clients to enable messaging");
        } else {
            statusLabel.setText("Connected (" + peerCount + " clients online) - Ready to chat");
        }
    }

    private void appendChat(String message) {
        SwingUtilities.invokeLater(() -> {
            chatArea.append(message + "\n");
            chatArea.setCaretPosition(chatArea.getDocument().getLength());
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new UdpChatClient().setVisible(true));
    }
}
