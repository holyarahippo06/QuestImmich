package de.hipposerver.questimmich;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Enumeration;
import java.util.Locale;
import java.util.TimeZone;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public class ImmichClient {
    public static final String PREF_FILE = "quest_immich_prefs";
    public static final String KEY_EXTERNAL_URL = "external_url";
    public static final String KEY_LAN_IP = "lan_ip";
    public static final String KEY_API_KEY = "api_key";
    public static final String KEY_ALBUM_NAME = "album_name";

    public static class Config {
        public final String externalUrl;
        public final String externalHost;
        public final String lanHost;
        public final int lanPort;
        public final String apiKey;
        public final String albumName;

        public Config(String externalUrl, String lanIp, String apiKey, String albumName) throws IOException {
            String ext = externalUrl == null ? "" : externalUrl.trim();
            if (!ext.isEmpty()) {
                if (ext.startsWith("http://")) {
                    throw new IllegalArgumentException("External URL must use https:// to protect your API key.");
                }
                if (!ext.startsWith("https://")) {
                    ext = "https://" + ext;
                }
            }
            while (ext.endsWith("/")) {
                ext = ext.substring(0, ext.length() - 1);
            }
            this.externalUrl = ext;
            this.externalHost = ext.isEmpty() ? "" : new URL(ext).getHost();

            String lan = lanIp == null ? "" : lanIp.trim();
            lan = lan.replaceFirst("^https?://", "");
            int slash = lan.indexOf('/');
            if (slash >= 0) lan = lan.substring(0, slash);
            int colon = lan.indexOf(':');
            if (colon >= 0) {
                this.lanHost = lan.substring(0, colon).trim();
                this.lanPort = Integer.parseInt(lan.substring(colon + 1).trim());
            } else {
                this.lanHost = lan;
                this.lanPort = 443;
            }

            this.apiKey = apiKey == null ? "" : apiKey.trim();
            this.albumName = albumName == null ? "" : albumName.trim();
        }
    }

    public static class HttpResponse {
        public final int code;
        public final String body;
        public HttpResponse(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    public static boolean isLanDirectReachable(Config cfg) {
        if (cfg.lanHost.isEmpty() || cfg.externalHost.isEmpty()) return false;
        try {
            boolean hasPrivateIp = false;
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                Enumeration<InetAddress> addrs = ifaces.nextElement().getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.isSiteLocalAddress()) {
                        hasPrivateIp = true;
                        break;
                    }
                }
            }
            if (!hasPrivateIp) return false;
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(cfg.lanHost, cfg.lanPort), 800);
                return true;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static HttpResponse doLanRequest(Config cfg, String method, String path, String contentType,
                                            byte[] headerBytes, File file, byte[] footerBytes, long bodyLen) throws IOException {
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(cfg.lanHost, cfg.lanPort), 15000);
        try (SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                .createSocket(raw, cfg.externalHost, cfg.lanPort, true)) {
            ssl.setSoTimeout(60000);
            ssl.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(cfg.externalHost, ssl.getSession())) {
                throw new SSLPeerUnverifiedException("Hostname " + cfg.externalHost + " not verified");
            }

            StringBuilder req = new StringBuilder();
            req.append(method).append(" ").append(path).append(" HTTP/1.0\r\n");
            req.append("Host: ").append(cfg.externalHost).append("\r\n");
            req.append("x-api-key: ").append(cfg.apiKey).append("\r\n");
            if (contentType != null) req.append("Content-Type: ").append(contentType).append("\r\n");
            if (bodyLen >= 0) req.append("Content-Length: ").append(bodyLen).append("\r\n");
            req.append("Connection: close\r\n\r\n");

            BufferedOutputStream out = new BufferedOutputStream(ssl.getOutputStream(), 65536);
            out.write(req.toString().getBytes(StandardCharsets.UTF_8));
            if (headerBytes != null) out.write(headerBytes);
            if (file != null) {
                try (InputStream fis = new BufferedInputStream(new FileInputStream(file))) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = fis.read(buf)) != -1) out.write(buf, 0, n);
                }
            }
            if (footerBytes != null) out.write(footerBytes);
            out.flush();

            BufferedReader br = new BufferedReader(new InputStreamReader(ssl.getInputStream(), StandardCharsets.UTF_8));
            String statusLine = br.readLine();
            int code = -1;
            if (statusLine != null) {
                String[] parts = statusLine.split(" ");
                if (parts.length >= 2) code = Integer.parseInt(parts[1].trim());
            }
            StringBuilder resp = new StringBuilder();
            String line;
            boolean inBody = false;
            while ((line = br.readLine()) != null) {
                if (!inBody) {
                    if (line.isEmpty()) inBody = true;
                } else {
                    resp.append(line);
                }
            }
            return new HttpResponse(code, resp.toString());
        }
    }

    private static HttpResponse doExternalRequest(Config cfg, String method, String path, String contentType,
                                                 byte[] headerBytes, File file, byte[] footerBytes, long bodyLen) throws IOException {
        HttpsURLConnection conn = (HttpsURLConnection) new URL(cfg.externalUrl + path).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("x-api-key", cfg.apiKey);
        if (contentType != null) conn.setRequestProperty("Content-Type", contentType);
        if (bodyLen >= 0) {
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(bodyLen);
            try (OutputStream out = new BufferedOutputStream(conn.getOutputStream(), 65536)) {
                if (headerBytes != null) out.write(headerBytes);
                if (file != null) {
                    try (InputStream fis = new BufferedInputStream(new FileInputStream(file))) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = fis.read(buf)) != -1) out.write(buf, 0, n);
                    }
                }
                if (footerBytes != null) out.write(footerBytes);
                out.flush();
            }
        }
        int code = conn.getResponseCode();
        InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder resp = new StringBuilder();
        if (stream != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) resp.append(line);
            }
        }
        conn.disconnect();
        return new HttpResponse(code, resp.toString());
    }

    public static HttpResponse jsonRequest(Config cfg, boolean useLan, String method, String path, String jsonBody) throws IOException {
        byte[] body = jsonBody == null ? null : jsonBody.getBytes(StandardCharsets.UTF_8);
        long len = body == null ? -1 : body.length;
        String ct = body == null ? null : "application/json";
        if (useLan) return doLanRequest(cfg, method, path, ct, body, null, null, len);
        return doExternalRequest(cfg, method, path, ct, body, null, null, len);
    }

    public static HttpResponse uploadFile(Config cfg, boolean useLan, String filePath) throws IOException {
        File file = new File(filePath);
        String fileName = file.getName();
        long fileLen = file.length();

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        String mtime = sdf.format(new Date(file.lastModified()));

        String assetId = "quest3-" + fileName + "-" + fileLen;
        String lower = fileName.toLowerCase(Locale.US);
        String mime = lower.endsWith(".mp4") ? "video/mp4"
                    : lower.endsWith(".png") ? "image/png"
                    : lower.endsWith(".heic") ? "image/heic"
                    : "image/jpeg";

        String boundary = "----HippoQuestBoundary" + System.currentTimeMillis();
        String crlf = "\r\n";

        StringBuilder sb = new StringBuilder();
        String[][] fields = {
            {"deviceAssetId", assetId},
            {"deviceId", "quest3"},
            {"fileCreatedAt", mtime},
            {"fileModifiedAt", mtime}
        };
        for (String[] f : fields) {
            sb.append("--").append(boundary).append(crlf)
              .append("Content-Disposition: form-data; name=\"").append(f[0]).append("\"").append(crlf).append(crlf)
              .append(f[1]).append(crlf);
        }
        sb.append("--").append(boundary).append(crlf)
          .append("Content-Disposition: form-data; name=\"assetData\"; filename=\"").append(fileName).append("\"").append(crlf)
          .append("Content-Type: ").append(mime).append(crlf).append(crlf);

        byte[] headerBytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        byte[] footerBytes = (crlf + "--" + boundary + "--" + crlf).getBytes(StandardCharsets.UTF_8);
        long totalLen = headerBytes.length + fileLen + footerBytes.length;
        String ct = "multipart/form-data; boundary=" + boundary;

        if (useLan) return doLanRequest(cfg, "POST", "/api/assets", ct, headerBytes, file, footerBytes, totalLen);
        return doExternalRequest(cfg, "POST", "/api/assets", ct, headerBytes, file, footerBytes, totalLen);
    }

    public static String findOrCreateAlbum(Config cfg, boolean useLan, String albumName) throws Exception {
        HttpResponse list = jsonRequest(cfg, useLan, "GET", "/api/albums", null);
        if (list.code < 200 || list.code >= 300) {
            throw new IOException("GET /api/albums failed (" + list.code + "): " + list.body);
        }
        {
            JSONArray arr = new JSONArray(list.body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                if (albumName.equals(obj.optString("albumName"))) {
                    return obj.getString("id");
                }
            }
        }
        JSONObject payload = new JSONObject();
        payload.put("albumName", albumName);
        HttpResponse created = jsonRequest(cfg, useLan, "POST", "/api/albums", payload.toString());
        if (created.code >= 200 && created.code < 300) {
            return new JSONObject(created.body).getString("id");
        }
        throw new IOException("Failed to create album (" + created.code + "): " + created.body);
    }

    public static void addAssetToAlbum(Config cfg, boolean useLan, String albumId, String assetId) throws Exception {
        JSONObject payload = new JSONObject();
        JSONArray ids = new JSONArray();
        ids.put(assetId);
        payload.put("ids", ids);
        HttpResponse res = jsonRequest(cfg, useLan, "PUT", "/api/albums/" + albumId + "/assets", payload.toString());
        if (res.code < 200 || res.code >= 300) {
            throw new IOException("Failed to add to album (" + res.code + "): " + res.body);
        }
    }
}
