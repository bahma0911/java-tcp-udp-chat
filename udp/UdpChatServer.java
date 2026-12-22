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
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * UDP-based multi-client chat server with a Swing GUI.
 * Listens for incoming datagrams, tracks registered clients by IP:port,
 * enforces that messages are only relayed when multiple clients are connected,
 * and broadcasts datagrams to all registered clients.
 */
public class UdpChatServer extends JFrame {

    private static final int BUFFER_SIZE = 4096;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final JTextField portField = new JTextField("6000", 6);
    private final JButton toggleButton = new JButton("Start Server");
    private final JLabel statusLabel = new JLabel("Status: Stopped");

    private final DefaultListModel<String> clientListModel = new DefaultListModel<>();
    private final JList<String> clientList = new JList<>(clientListModel);
    private final JTextArea logArea = new JTextArea();

    private final Map<String, ClientInfo> clients = new ConcurrentHashMap<>();
    private volatile DatagramSocket socket;
    private volatile boolean running = false;

    public UdpChatServer() {
        super("UDP Chat Server");
        initUI();
    }

    private void initUI() {
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                stopServer();
                dispose();
                System.exit(0);
            }
        });

        setSize(720, 480);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(8, 8));

        // Top control bar
        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
        topPanel.setBorder(new EmptyBorder(4, 6, 0, 6));
        topPanel.add(new JLabel("Port:"));
        topPanel.add(portField);
        topPanel.add(toggleButton);
        topPanel.add(Box.createHorizontalStrut(12));
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD));
        topPanel.add(statusLabel);
        add(topPanel, BorderLayout.NORTH);

        // Left panel: Connected clients
        JPanel clientsPanel = new JPanel(new BorderLayout(4, 4));
        clientsPanel.setBorder(BorderFactory.createTitledBorder("Connected Clients (0)"));
        clientList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        clientsPanel.add(new JScrollPane(clientList), BorderLayout.CENTER);
        clientsPanel.setPreferredSize(new Dimension(240, 0));

        // Right panel: Server log
        JPanel logPanel = new JPanel(new BorderLayout(4, 4));
        logPanel.setBorder(BorderFactory.createTitledBorder("Server Activity Log"));
        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logPanel.add(new JScrollPane(logArea), BorderLayout.CENTER);

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, clientsPanel, logPanel);
        splitPane.setDividerLocation(240);
        splitPane.setBorder(new EmptyBorder(0, 8, 8, 8));
        add(splitPane, BorderLayout.CENTER);

        toggleButton.addActionListener(e -> {
            if (running) {
                stopServer();
            } else {
                startServer();
            }
        });
    }

    private void startServer() {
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
            socket = new DatagramSocket(port);
            running = true;
            portField.setEnabled(false);
            toggleButton.setText("Stop Server");
            statusLabel.setText("Status: Listening on UDP port " + port);
            appendLog("UDP Server started on port " + port + ".");

            Thread receiveThread = new Thread(this::receiveLoop, "UDP-Receive-Thread");
            receiveThread.setDaemon(true);
            receiveThread.start();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Failed to start UDP server: " + ex.getMessage(),
                    "Server Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void receiveLoop() {
        byte[] buffer = new byte[BUFFER_SIZE];
        while (running) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);

                String message = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8).trim();
                InetAddress address = packet.getAddress();
                int port = packet.getPort();
                String key = address.getHostAddress() + ":" + port;

                handleDatagram(key, address, port, message);
            } catch (IOException ex) {
                if (running) {
                    appendLog("Error receiving datagram: " + ex.getMessage());
                }
            }
        }
    }

    private void handleDatagram(String key, InetAddress address, int port, String message) {
        if (message.startsWith("JOIN:")) {
            String requestedName = message.substring(5).trim();
            String username = requestedName.isEmpty() ? "Client-" + port : requestedName;
            ClientInfo info = new ClientInfo(username, address, port);
            boolean isNew = (clients.put(key, info) == null);

            refreshClientList();
            if (isNew) {
                appendLog("Connected: " + info.getDisplayLabel());
                broadcast("INFO:[Server] " + username + " (" + address.getHostAddress() + ") joined the chat.");
            }
            broadcastClientCount();
        } else if (message.startsWith("MSG:")) {
            ClientInfo sender = clients.get(key);
            if (sender == null) {
                return;
            }
            String text = message.substring(4);
            if (clients.size() <= 1) {
                sendTo("INFO:[Server] Cannot send message: no other clients are connected.", sender);
            } else {
                appendLog("Message from " + sender.username + " (" + address.getHostAddress() + "): " + text);
                broadcast("CHAT:" + sender.username + ": " + text);
            }
        } else if (message.equals("LEAVE")) {
            ClientInfo removed = clients.remove(key);
            if (removed != null) {
                refreshClientList();
                appendLog("Disconnected: " + removed.getDisplayLabel());
                broadcast("INFO:[Server] " + removed.username + " left the chat.");
                broadcastClientCount();
            }
        }
    }

    private void stopServer() {
        if (!running) {
            return;
        }
        running = false;
        broadcast("INFO:[Server] Server is shutting down.");
        clients.clear();
        refreshClientList();

        if (socket != null && !socket.isClosed()) {
            socket.close();
        }

        SwingUtilities.invokeLater(() -> {
            portField.setEnabled(true);
            toggleButton.setText("Start Server");
            statusLabel.setText("Status: Stopped");
        });
        appendLog("UDP Server stopped.");
    }

    private void broadcast(String payload) {
        for (ClientInfo client : clients.values()) {
            sendTo(payload, client);
        }
    }

    private void broadcastClientCount() {
        broadcast("COUNT:" + clients.size());
    }

    private void sendTo(String payload, ClientInfo client) {
        if (socket == null || socket.isClosed()) {
            return;
        }
        byte[] data = payload.getBytes(StandardCharsets.UTF_8);
        DatagramPacket packet = new DatagramPacket(data, data.length, client.address, client.port);
        try {
            socket.send(packet);
        } catch (IOException ex) {
            appendLog("Failed to send to " + client.getDisplayLabel() + ": " + ex.getMessage());
        }
    }

    private void refreshClientList() {
        SwingUtilities.invokeLater(() -> {
            clientListModel.clear();
            for (ClientInfo info : clients.values()) {
                clientListModel.addElement(info.getDisplayLabel());
            }
            Container parent = clientList.getParent().getParent().getParent();
            if (parent instanceof JPanel panel) {
                panel.setBorder(BorderFactory.createTitledBorder(
                        "Connected Clients (" + clients.size() + ")"));
            }
        });
    }

    private void appendLog(String message) {
        String timestamped = "[" + LocalTime.now().format(TIME_FMT) + "] " + message + "\n";
        SwingUtilities.invokeLater(() -> {
            logArea.append(timestamped);
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private record ClientInfo(String username, InetAddress address, int port) {
        String getDisplayLabel() {
            return username + " (" + address.getHostAddress() + ":" + port + ")";
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new UdpChatServer().setVisible(true));
    }
}
