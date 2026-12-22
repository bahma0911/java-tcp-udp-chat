package tcp;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * TCP-based multi-client chat server with a Swing GUI.
 * Listens for incoming TCP connections, tracks connected clients with their IP addresses,
 * enforces that messages are only relayed when multiple clients are connected,
 * and broadcasts messages to all connected clients.
 */
public class TcpChatServer extends JFrame {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final JTextField portField = new JTextField("5000", 6);
    private final JButton toggleButton = new JButton("Start Server");
    private final JLabel statusLabel = new JLabel("Status: Stopped");

    private final DefaultListModel<String> clientListModel = new DefaultListModel<>();
    private final JList<String> clientList = new JList<>(clientListModel);
    private final JTextArea logArea = new JTextArea();

    private final List<ClientHandler> clients = new CopyOnWriteArrayList<>();
    private volatile ServerSocket serverSocket;
    private volatile boolean running = false;

    public TcpChatServer() {
        super("TCP Chat Server");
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
            serverSocket = new ServerSocket(port);
            running = true;
            portField.setEnabled(false);
            toggleButton.setText("Stop Server");
            statusLabel.setText("Status: Listening on port " + port);
            appendLog("Server started on port " + port + ".");

            Thread acceptThread = new Thread(this::acceptLoop, "TCP-Accept-Thread");
            acceptThread.setDaemon(true);
            acceptThread.start();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Failed to start server: " + ex.getMessage(),
                    "Server Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket clientSocket = serverSocket.accept();
                ClientHandler handler = new ClientHandler(clientSocket);
                Thread clientThread = new Thread(handler, "TCP-Client-" + clientSocket.getPort());
                clientThread.setDaemon(true);
                clientThread.start();
            } catch (IOException ex) {
                if (running) {
                    appendLog("Error accepting connection: " + ex.getMessage());
                }
            }
        }
    }

    private void stopServer() {
        if (!running) {
            return;
        }
        running = false;
        broadcast("INFO:[Server] Server is shutting down.");

        for (ClientHandler client : clients) {
            client.close();
        }
        clients.clear();
        refreshClientList();

        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }

        SwingUtilities.invokeLater(() -> {
            portField.setEnabled(true);
            toggleButton.setText("Start Server");
            statusLabel.setText("Status: Stopped");
        });
        appendLog("Server stopped.");
    }

    private void broadcast(String protocolLine) {
        for (ClientHandler client : clients) {
            client.send(protocolLine);
        }
    }

    private void broadcastClientCount() {
        broadcast("COUNT:" + clients.size());
    }

    private void refreshClientList() {
        SwingUtilities.invokeLater(() -> {
            clientListModel.clear();
            for (ClientHandler c : clients) {
                clientListModel.addElement(c.getDisplayLabel());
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

    private class ClientHandler implements Runnable {
        private final Socket socket;
        private final String clientIp;
        private final int clientPort;
        private PrintWriter out;
        private BufferedReader in;
        private String username = "Unknown";
        private volatile boolean registered = false;

        ClientHandler(Socket socket) {
            this.socket = socket;
            this.clientIp = socket.getInetAddress().getHostAddress();
            this.clientPort = socket.getPort();
        }

        String getDisplayLabel() {
            return username + " (" + clientIp + ":" + clientPort + ")";
        }

        void send(String message) {
            if (out != null) {
                out.println(message);
            }
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }

        @Override
        public void run() {
            try {
                in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                out = new PrintWriter(socket.getOutputStream(), true);

                String line;
                while ((line = in.readLine()) != null) {
                    if (line.startsWith("JOIN:")) {
                        String requestedName = line.substring(5).trim();
                        username = requestedName.isEmpty() ? "Client-" + clientPort : requestedName;
                        clients.add(this);
                        registered = true;
                        refreshClientList();
                        appendLog("Connected: " + getDisplayLabel());
                        broadcast("INFO:[Server] " + username + " (" + clientIp + ") joined the chat.");
                        broadcastClientCount();
                    } else if (line.startsWith("MSG:")) {
                        String text = line.substring(4);
                        if (clients.size() <= 1) {
                            send("INFO:[Server] Cannot send message: no other clients are connected.");
                        } else {
                            appendLog("Message from " + username + " (" + clientIp + "): " + text);
                            broadcast("CHAT:" + username + ": " + text);
                        }
                    } else if (line.equals("LEAVE")) {
                        break;
                    }
                }
            } catch (IOException ex) {
                if (running && registered) {
                    appendLog("Connection lost for " + getDisplayLabel() + ": " + ex.getMessage());
                }
            } finally {
                if (registered) {
                    clients.remove(this);
                    refreshClientList();
                    appendLog("Disconnected: " + getDisplayLabel());
                    if (running) {
                        broadcast("INFO:[Server] " + username + " left the chat.");
                        broadcastClientCount();
                    }
                }
                close();
            }
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new TcpChatServer().setVisible(true));
    }
}
