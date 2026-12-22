# Java TCP & UDP Multi-Client Chat Applications

A pair of client-server chat applications built in Java using **TCP** (`ServerSocket` / `Socket`) and **UDP** (`DatagramSocket` / `DatagramPacket`) with **Java Swing** GUIs.

## Project Structure

```text
.
├── tcp/
│   ├── TcpChatServer.java   # TCP server GUI (default port: 5000)
│   └── TcpChatClient.java   # TCP client GUI
└── udp/
    ├── UdpChatServer.java   # UDP server GUI (default port: 6000)
    └── UdpChatClient.java   # UDP client GUI
```

---

## How the Program Works

Both applications implement a simple text-based protocol over their respective transport protocols and enforce the same chat rules:

### Message Protocol
- `JOIN:<username>` — Sent by a client when connecting to register with the server.
- `MSG:<text>` — Sent by a client to broadcast a chat message.
- `LEAVE` — Sent by a client when disconnecting cleanly.
- `CHAT:<username>: <text>` — Broadcast by the server to all connected clients when a message is sent.
- `INFO:<text>` — Broadcast by the server for join/leave/system notifications.
- `COUNT:<n>` — Broadcast by the server whenever the number of connected clients changes.

### Key Behaviors
- **Client IP Display:** Both servers display every connected client in the **Connected Clients** list as `username (ip:port)` and log connections, disconnections, and relayed messages with timestamps.
- **Broadcast to All Clients:** Any message sent by one client is broadcast by the server to **all** connected clients, including the sender.
- **Multi-Client Messaging Rule:** Using `COUNT:<n>`, each client enables its message input field and **Send** button only when `connected && peerCount > 1`. If only 1 client is connected, sending is disabled until another client joins.
- **Independent Connect/Disconnect:** Clients can connect or disconnect at any time without affecting the server or other connected clients.
- **Thread-Safe Swing UI:** Network I/O runs on background daemon threads, and all GUI updates are dispatched on the Swing Event Dispatch Thread via `SwingUtilities.invokeLater(...)`.

### TCP vs. UDP Implementation Details

| Aspect | TCP (`tcp/`) | UDP (`udp/`) |
| :--- | :--- | :--- |
| **Connection** | Connection-oriented (`ServerSocket.accept()`, `Socket`). Each client gets a dedicated `ClientHandler` thread. | Connectionless (`DatagramSocket`, `DatagramPacket`). Server tracks peers in a `ConcurrentHashMap` keyed by `ip:port`. |
| **Reliability** | Reliable, ordered byte stream with built-in acknowledgments and retransmission. | Best-effort datagrams; packets may be lost or reordered without built-in retransmission. |
| **Data Transmission** | Newline-delimited text over `BufferedReader` / `PrintWriter`. | Discrete UTF-8 `DatagramPacket` payloads (4096-byte buffer). |
| **Error Handling** | Detects dropped connections via `readLine() == null` or `IOException`. | Relies on explicit `LEAVE` datagrams and socket `IOException` handling. |

---

## Prerequisites

- **Java Development Kit (JDK) 17+** (tested with OpenJDK 21). Swing is included in the standard JDK, so no external libraries are required.

---

## Compilation

From the repository root:

```bash
mkdir -p out
javac -d out tcp/TcpChatServer.java tcp/TcpChatClient.java udp/UdpChatServer.java udp/UdpChatClient.java
```

---

## How to Run & Test on One Device

You can run the server and 3 (or more) client instances on a single computer using `127.0.0.1` (`localhost`).

### TCP Chat (Port `5000`)
1. **Start the server** (Terminal 1):
   ```bash
   java -cp out tcp.TcpChatServer
   ```
   Click **Start Server**.
2. **Start 3 clients** (Terminals 2, 3, and 4):
   ```bash
   java -cp out tcp.TcpChatClient
   java -cp out tcp.TcpChatClient
   java -cp out tcp.TcpChatClient
   ```
3. In each client window, keep Host as `127.0.0.1`, Port as `5000`, enter a unique **Name** (e.g., `Alice`, `Bob`, `Charlie`), and click **Connect**.

### UDP Chat (Port `6000`)
1. **Start the server** (Terminal 1):
   ```bash
   java -cp out udp.UdpChatServer
   ```
   Click **Start Server**.
2. **Start 3 clients** (Terminals 2, 3, and 4):
   ```bash
   java -cp out udp.UdpChatClient
   java -cp out udp.UdpChatClient
   java -cp out udp.UdpChatClient
   ```
3. In each client window, keep Host as `127.0.0.1`, Port as `6000`, enter a unique **Name**, and click **Connect**.

---

## How to Run & Test on Multiple Devices (LAN / Wi-Fi)

To run the server on one computer and clients on other computers on the same local network:

1. **Ensure all devices are on the same network** (e.g., same Wi-Fi or LAN).
2. **Find the server machine's local IP address:**
   - **Linux / macOS:** `hostname -I` or `ip addr` (look for an address like `192.168.x.x` or `10.x.x.x`).
   - **Windows:** `ipconfig` (look for **IPv4 Address**).
3. **Allow the server ports through the server's firewall:**
   - **TCP:** Port `5000` (e.g., `sudo ufw allow 5000/tcp` on Ubuntu).
   - **UDP:** Port `6000` (e.g., `sudo ufw allow 6000/udp` on Ubuntu).
4. **Start the server** on the server machine (`TcpChatServer` or `UdpChatServer`) and click **Start Server**.
5. **Start the clients** on the other devices (and optionally on the server machine too).
6. On each client, set **Host** to the server machine's LAN IP address (e.g., `192.168.1.25`), keep the matching **Port** (`5000` for TCP or `6000` for UDP), enter a unique **Name**, and click **Connect**.

---

## Verification Checklist

1. Connect **1 client** — confirm the message box and **Send** button remain disabled (`Waiting for other clients to enable messaging`).
2. Connect **2nd and 3rd clients** — confirm the server displays all 3 clients with their IP addresses and ports, and messaging becomes enabled on all clients.
3. Send a message from one client — confirm it appears on **all** connected client windows.
4. Disconnect one client — confirm the remaining clients stay connected and can continue chatting, and that the disconnected client can rejoin at any time.
