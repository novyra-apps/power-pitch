package ppitch;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Enumeration;

public class NetManager {
    public interface Listener {
        void onConnected(String peerIp);
        void onMessageReceived(String message);
        void onError(String error);
        void onDisconnected();
    }

    public interface DiscoveryListener {
        void onHostDiscovered(String hostIp, String roomName);
        void onDiscoveryTimeout();
    }

    private ServerSocket serverSocket;
    private Socket socket;
    private PrintWriter writer;
    private BufferedReader reader;
    private DatagramSocket discoverySocket;
    private boolean isRunning;
    private Listener listener;

    public static String getLocalIpAddress() {
        try {
            for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces(); en.hasMoreElements();) {
                NetworkInterface intf = en.nextElement();
                for (Enumeration<InetAddress> enumIpAddr = intf.getInetAddresses(); enumIpAddr.hasMoreElements();) {
                    InetAddress inetAddress = enumIpAddr.nextElement();
                    if (!inetAddress.isLoopbackAddress() && inetAddress.isSiteLocalAddress()) {
                        return inetAddress.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return "127.0.0.1";
    }

    public static String getPinFromIp(String ip) {
        if (ip == null || !ip.contains(".")) return "1115";
        String[] parts = ip.split("\\.");
        if (parts.length == 4) {
            try {
                int p3 = Integer.parseInt(parts[2]);
                int p4 = Integer.parseInt(parts[3]);
                return String.format(java.util.Locale.US, "%02d%02d", p3 % 100, p4 % 100);
            } catch (Exception ignored) {}
        }
        return "1115";
    }

    public static String getIpFromPin(String pin) {
        if (pin == null || pin.length() < 4) return getLocalIpAddress();
        try {
            String myIp = getLocalIpAddress();
            String[] parts = myIp.split("\\.");
            if (parts.length == 4) {
                int p3 = Integer.parseInt(pin.substring(0, 2));
                int p4 = Integer.parseInt(pin.substring(2, 4));
                return parts[0] + "." + parts[1] + "." + p3 + "." + p4;
            }
        } catch (Exception ignored) {}
        return getLocalIpAddress();
    }

    public void startHost(final int port, final Listener l) {
        this.listener = l;
        this.isRunning = true;
        startDiscoveryResponder();
        new Thread(new Runnable() {
            public void run() {
                try {
                    serverSocket = new ServerSocket(port);
                    socket = serverSocket.accept();
                    setupStreams();
                    if (listener != null) listener.onConnected(socket.getInetAddress().getHostAddress());
                    listen();
                } catch (Exception e) {
                    if (listener != null) listener.onError("فشل إنشاء الخادم: " + e.getMessage());
                }
            }
        }).start();
    }

    private void startDiscoveryResponder() {
        new Thread(new Runnable() {
            public void run() {
                try {
                    discoverySocket = new DatagramSocket(8889);
                    byte[] buf = new byte[256];
                    while (isRunning) {
                        DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                        discoverySocket.receive(pkt);
                        String req = new String(pkt.getData(), 0, pkt.getLength());
                        if (req.contains("POWERPITCH_DISCOVER")) {
                            byte[] respData = ("POWERPITCH_OFFER:" + getLocalIpAddress()).getBytes();
                            DatagramPacket respPkt = new DatagramPacket(respData, respData.length, pkt.getAddress(), pkt.getPort());
                            discoverySocket.send(respPkt);
                        }
                    }
                } catch (Exception ignored) {}
            }
        }).start();
    }

    public void discoverHosts(final DiscoveryListener dl) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    DatagramSocket ds = new DatagramSocket();
                    ds.setSoTimeout(3000);
                    ds.setBroadcast(true);
                    byte[] req = "POWERPITCH_DISCOVER".getBytes();
                    DatagramPacket pkt = new DatagramPacket(req, req.length, InetAddress.getByName("255.255.255.255"), 8889);
                    ds.send(pkt);

                    byte[] buf = new byte[256];
                    DatagramPacket resp = new DatagramPacket(buf, buf.length);
                    ds.receive(resp);
                    String msg = new String(resp.getData(), 0, resp.getLength());
                    ds.close();

                    if (msg.startsWith("POWERPITCH_OFFER:")) {
                        String hostIp = msg.substring(17);
                        if (!hostIp.equals(getLocalIpAddress()) && !hostIp.equals("127.0.0.1")) {
                            if (dl != null) dl.onHostDiscovered(hostIp, "غرفة صديق قريب");
                        } else {
                            if (dl != null) dl.onDiscoveryTimeout();
                        }
                    } else if (dl != null) {
                        dl.onDiscoveryTimeout();
                    }
                } catch (Exception e) {
                    if (dl != null) dl.onDiscoveryTimeout();
                }
            }
        }).start();
    }

    public void connectHost(final String hostIp, final int port, final Listener l) {
        String myIp = getLocalIpAddress();
        if (hostIp != null && (hostIp.equals("127.0.0.1") || hostIp.equals("localhost") || hostIp.equals(myIp))) {
            if (l != null) l.onError("لا يمكنك الاتصال بنفس الهاتف! يجب وجود هاتف أندرويد آخر على الشبكة.");
            return;
        }
        this.listener = l;
        this.isRunning = true;
        new Thread(new Runnable() {
            public void run() {
                try {
                    socket = new Socket(hostIp, port);
                    setupStreams();
                    if (listener != null) listener.onConnected(socket.getInetAddress().getHostAddress());
                    listen();
                } catch (Exception e) {
                    if (listener != null) listener.onError("تعذر الاتصال بالخصم: " + e.getMessage());
                }
            }
        }).start();
    }

    private void setupStreams() throws Exception {
        writer = new PrintWriter(socket.getOutputStream(), true);
        reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
    }

    private void listen() {
        try {
            String line;
            while (isRunning && (line = reader.readLine()) != null) {
                if (listener != null) listener.onMessageReceived(line);
            }
        } catch (Exception e) {
            if (listener != null) listener.onDisconnected();
        }
    }

    public void send(String msg) {
        if (writer != null && isRunning) {
            writer.println(msg);
        }
    }

    public void close() {
        isRunning = false;
        try { if (writer != null) writer.close(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        try { if (serverSocket != null) serverSocket.close(); } catch (Exception ignored) {}
        try { if (discoverySocket != null) discoverySocket.close(); } catch (Exception ignored) {}
    }
}
