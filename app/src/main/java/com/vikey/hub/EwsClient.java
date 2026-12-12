package com.vikey.hub;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * May khach Exchange Web Services (EWS) toi thieu cho Exchange rieng cua cong ty: HTTPS, dang nhap Basic hoac NTLMv2,
 * liet ke thu hop thu den, tai thu dang MIME, gui thu. Chi ASCII trong ma nguon (thong bao tieng Viet o lop Kotlin).
 * Khong bao gio xoa hay sua thu tren may chu.
 */
public final class EwsClient implements Closeable {

    public static final class Cfg {
        public String host = "";
        public int port = 443;
        public String path = "/EWS/Exchange.asmx";
        public String email = "";
        public String user = "";     // ten dang nhap (de trong = email)
        public String domain = "";
        public String pass = "";
        public String pin = "";      // SHA-256 (hex thuong) cua chung chi may chu da tin cay thu cong
    }

    /** Sai ten dang nhap / mat khau (HTTP 401 sau khi thu moi cach). */
    public static final class AuthException extends IOException {
        public AuthException(String m) { super(m); }
    }

    /** Loi tu EWS hoac HTTP: code la ResponseCode cua EWS (vd ErrorItemNotFound) hoac "http404"... */
    public static final class EwsException extends IOException {
        public final String code;
        public EwsException(String code, String msg) { super(msg == null || msg.isEmpty() ? code : code + ": " + msg); this.code = code; }
    }

    public static final class Item {
        public String id = "";
        public long date;
        public long size;
        public boolean read;
    }

    public static final class Listing {
        public List<Item> items = new ArrayList<Item>();
        public int total = -1;
    }

    /** Tach "mail.cty.vn", "mail.cty.vn:8443" hoac "https://mail.cty.vn/EWS/Exchange.asmx" thanh host, port, duong dan. */
    public static void parseServer(Cfg c, String s) {
        String t = s == null ? "" : s.trim();
        String low = t.toLowerCase(Locale.ROOT);
        if (low.startsWith("https://")) t = t.substring(8);
        else if (low.startsWith("http://")) t = t.substring(7);
        String path = "";
        int slash = t.indexOf('/');
        if (slash >= 0) { path = t.substring(slash); t = t.substring(0, slash); }
        int colon = t.lastIndexOf(':');
        c.port = 443;
        if (colon > 0) {
            try { c.port = Integer.parseInt(t.substring(colon + 1)); t = t.substring(0, colon); } catch (NumberFormatException e) { }
        }
        c.host = t;
        c.path = path.length() > 1 ? path : "/EWS/Exchange.asmx";
    }

    // ------------------------------------------------------------------ ket noi
    private final Cfg cfg;
    private final SSLSocketFactory factory;
    private Socket sock;
    private InputStream in;
    private OutputStream out;
    private X509Certificate leaf;
    private boolean authed;          // ket noi hien tai da xac thuc (NTLM gan voi ket noi)
    private String scheme;           // "basic" | "ntlm" | "none" khi da biet
    private boolean offeredBasic, offeredNtlm, offeredOther;
    private boolean probed;

    public EwsClient(Cfg cfg) throws IOException {
        this.cfg = cfg;
        this.factory = factory(cfg.pin);
    }

    private static X509TrustManager defaultTm() throws IOException {
        try {
            TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            f.init((KeyStore) null);
            for (TrustManager t : f.getTrustManagers()) if (t instanceof X509TrustManager) return (X509TrustManager) t;
        } catch (Exception e) { throw new IOException("tls-init", e); }
        throw new IOException("tls-init");
    }

    static String sha256Hex(X509Certificate c) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(c.getEncoded());
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    private static SSLSocketFactory factory(final String pin) throws IOException {
        if (pin == null || pin.isEmpty()) return (SSLSocketFactory) SSLSocketFactory.getDefault();
        final X509TrustManager def = defaultTm();
        X509TrustManager tm = new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] chain, String type) throws java.security.cert.CertificateException { def.checkClientTrusted(chain, type); }
            public void checkServerTrusted(X509Certificate[] chain, String type) throws java.security.cert.CertificateException {
                if (chain != null && chain.length > 0 && sha256Hex(chain[0]).equals(pin)) return;
                def.checkServerTrusted(chain, type);
            }
            public X509Certificate[] getAcceptedIssuers() { return def.getAcceptedIssuers(); }
        };
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{tm}, null);
            return ctx.getSocketFactory();
        } catch (Exception e) { throw new IOException("tls-init", e); }
    }

    /** Lay dau van tay SHA-256 cua chung chi may chu (khong gui mat khau, khong kiem tra do tin cay). */
    public static String fetchFingerprint(String host, int port) throws IOException {
        final X509Certificate[][] got = new X509Certificate[1][];
        X509TrustManager all = new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String t) { }
            public void checkServerTrusted(X509Certificate[] c, String t) { got[0] = c; }
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        Socket base = new Socket();
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{all}, null);
            base.connect(new InetSocketAddress(host, port), 15000);
            base.setSoTimeout(20000);
            SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(base, host, port, true);
            s.startHandshake();
            s.close();
        } catch (IOException e) { throw e; } catch (Exception e) { throw new IOException("tls-init", e); }
        finally { try { base.close(); } catch (Exception e) { } }
        if (got[0] == null || got[0].length == 0) throw new IOException("no-cert");
        return sha256Hex(got[0][0]);
    }

    private void open() throws IOException {
        closeSocket();
        Socket base = new Socket();
        base.connect(new InetSocketAddress(cfg.host, cfg.port), 15000);
        base.setSoTimeout(60000);
        SSLSocket s = (SSLSocket) factory.createSocket(base, cfg.host, cfg.port, true);
        s.setUseClientMode(true);
        s.startHandshake();
        X509Certificate lf = null;
        try {
            java.security.cert.Certificate[] chain = s.getSession().getPeerCertificates();
            if (chain.length > 0 && chain[0] instanceof X509Certificate) lf = (X509Certificate) chain[0];
        } catch (SSLPeerUnverifiedException e) { s.close(); throw e; }
        boolean pinned = lf != null && !cfg.pin.isEmpty() && sha256Hex(lf).equals(cfg.pin);
        if (!pinned && !HttpsURLConnection.getDefaultHostnameVerifier().verify(cfg.host, s.getSession())) {
            s.close();
            throw new SSLPeerUnverifiedException("hostname " + cfg.host);
        }
        leaf = lf;
        sock = s;
        in = new BufferedInputStream(s.getInputStream(), 16384);
        out = s.getOutputStream();
        authed = false;
    }

    private void closeSocket() {
        try { if (sock != null) sock.close(); } catch (Exception e) { }
        sock = null; in = null; out = null; authed = false;
    }

    @Override public void close() { closeSocket(); }

    // ------------------------------------------------------------------ HTTP
    private static final class Resp {
        int status;
        Map<String, List<String>> h = new HashMap<String, List<String>>();
        byte[] body = new byte[0];
        boolean close;
        List<String> all(String k) { List<String> l = h.get(k.toLowerCase(Locale.ROOT)); return l == null ? new ArrayList<String>() : l; }
        String first(String k) { List<String> l = all(k); return l.isEmpty() ? "" : l.get(0); }
    }

    private String line() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        while (true) {
            int c = in.read();
            if (c < 0) throw new EOFException();
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 65536) throw new IOException("header-too-long");
        }
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private void readFully(byte[] dst, int len) throws IOException {
        int n = 0;
        while (n < len) {
            int r = in.read(dst, n, len - n);
            if (r < 0) throw new EOFException();
            n += r;
        }
    }

    private Resp readHead() throws IOException {
        Resp r = new Resp();
        while (true) {
            String st = line();
            String[] p = st.split(" ", 3);
            if (p.length < 2 || !p[0].startsWith("HTTP/")) throw new IOException("bad-status");
            try { r.status = Integer.parseInt(p[1].trim()); } catch (NumberFormatException e) { throw new IOException("bad-status"); }
            r.h.clear();
            while (true) {
                String l = line();
                if (l.isEmpty()) break;
                int c = l.indexOf(':');
                if (c <= 0) continue;
                String k = l.substring(0, c).trim().toLowerCase(Locale.ROOT);
                String v = l.substring(c + 1).trim();
                List<String> list = r.h.get(k);
                if (list == null) { list = new ArrayList<String>(); r.h.put(k, list); }
                list.add(v);
            }
            if (r.status != 100) break;
        }
        return r;
    }

    private Resp readResp() throws IOException {
        Resp r = readHead();
        readBody(r);
        return r;
    }

    private void readBody(Resp r) throws IOException {
        String conn = r.first("connection").toLowerCase(Locale.ROOT);
        r.close = conn.contains("close");
        String te = r.first("transfer-encoding").toLowerCase(Locale.ROOT);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        if (te.contains("chunked")) {
            while (true) {
                String sz = line().trim();
                int sc = sz.indexOf(';');
                if (sc >= 0) sz = sz.substring(0, sc).trim();
                int n;
                try { n = Integer.parseInt(sz, 16); } catch (NumberFormatException e) { throw new IOException("bad-chunk"); }
                if (n == 0) break;
                if (body.size() + (long) n > 80_000_000L) throw new IOException("too-big");
                byte[] buf = new byte[n];
                readFully(buf, n);
                body.write(buf, 0, n);
                line();   // CRLF sau moi chunk
            }
            while (!line().isEmpty()) { }   // trailer
        } else if (!r.first("content-length").isEmpty()) {
            long n;
            try { n = Long.parseLong(r.first("content-length").trim()); } catch (NumberFormatException e) { throw new IOException("bad-length"); }
            if (n > 80_000_000L) throw new IOException("too-big");
            byte[] buf = new byte[(int) n];
            readFully(buf, (int) n);
            body.write(buf, 0, buf.length);
        } else if (r.status != 204 && r.status != 304) {
            byte[] buf = new byte[8192];
            int k;
            while ((k = in.read(buf)) >= 0) { body.write(buf, 0, k); if (body.size() > 80_000_000) throw new IOException("too-big"); }
            r.close = true;
        }
        r.body = body.toByteArray();
    }

    private void writeReq(byte[] body, String authorization) throws IOException {
        StringBuilder h = new StringBuilder();
        h.append("POST ").append(cfg.path).append(" HTTP/1.1\r\n");
        h.append("Host: ").append(cfg.host);
        if (cfg.port != 443) h.append(':').append(cfg.port);
        h.append("\r\n");
        h.append("User-Agent: VietHub\r\nAccept: text/xml\r\nContent-Type: text/xml; charset=utf-8\r\n");
        h.append("Content-Length: ").append(body.length).append("\r\nConnection: keep-alive\r\n");
        if (authorization != null) h.append("Authorization: ").append(authorization).append("\r\n");
        h.append("\r\n");
        out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (body.length > 0) out.write(body);
        out.flush();
    }

    private Resp post(byte[] body, String authorization) throws IOException {
        writeReq(body, authorization);
        return readResp();
    }

    // ------------------------------------------------------------------ xac thuc
    private String loginName() {
        String u = cfg.user.isEmpty() ? cfg.email : cfg.user;
        if (!cfg.domain.isEmpty() && u.indexOf('\\') < 0 && u.indexOf('@') < 0) return cfg.domain + "\\" + u;
        return u;
    }

    private String basicHeader() {
        String v = loginName() + ":" + cfg.pass;
        return "Basic " + Base64.getEncoder().encodeToString(v.getBytes(StandardCharsets.UTF_8));
    }

    private void readOffers(Resp r) {
        offeredBasic = false; offeredNtlm = false; offeredOther = false;
        for (String v : r.all("www-authenticate")) {
            String s = v.trim().toLowerCase(Locale.ROOT);
            if (s.startsWith("basic")) offeredBasic = true;
            else if (s.startsWith("ntlm")) offeredNtlm = true;
            else offeredOther = true;
        }
    }

    /** NTLM tren ket noi hien tai: Type1 (than rong) -> Type2 -> Type3 kem than that. */
    private Resp ntlm(byte[] body) throws IOException {
        byte[] t1 = Ntlm.negotiate();
        Resp r1 = post(new byte[0], "NTLM " + Base64.getEncoder().encodeToString(t1));
        if (r1.status != 401) {
            if (r1.status == 200) return null;   // khong can xac thuc
            throw statusError(r1);
        }
        String t2s = null;
        for (String v : r1.all("www-authenticate")) {
            String s = v.trim();
            if (s.regionMatches(true, 0, "NTLM ", 0, 5)) { t2s = s.substring(5).trim(); break; }
        }
        if (t2s == null || t2s.isEmpty() || r1.close) throw new IOException("ntlm-handshake");
        byte[] t2 = Base64.getDecoder().decode(t2s);
        byte[] cbt = null;
        if (leaf != null) {
            String alg = leaf.getSigAlgName().toUpperCase(Locale.ROOT);
            String hash = alg.contains("SHA512") ? "SHA-512" : alg.contains("SHA384") ? "SHA-384" : "SHA-256";
            try { cbt = Ntlm.channelBinding(MessageDigest.getInstance(hash).digest(leaf.getEncoded())); } catch (Exception e) { cbt = null; }
        }
        String u = cfg.user.isEmpty() ? cfg.email : cfg.user;
        String d = cfg.domain;
        int bs = u.indexOf('\\');
        if (bs >= 0) { if (d.isEmpty()) d = u.substring(0, bs); u = u.substring(bs + 1); }
        byte[] t3 = Ntlm.authenticate(t1, t2, u, d, cfg.pass, "VIETHUB", cbt, "HTTP/" + cfg.host, null, null);
        return post(body, "NTLM " + Base64.getEncoder().encodeToString(t3));
    }

    private IOException statusError(Resp r) {
        String text = new String(r.body, StandardCharsets.UTF_8);
        String code = firstTag(text, "ResponseCode");
        if (code.isEmpty()) code = "http" + r.status;
        return new EwsException(code, firstTag(text, "MessageText"));
    }

    /** Gui mot yeu cau da xac thuc. Tra ve phan hoi HTTP 200 (hoac nem loi). */
    private Resp sendAuthed(byte[] body) throws IOException {
        if (sock == null) open();
        if (authed) {
            Resp r = post(body, "basic".equals(scheme) ? basicHeader() : null);
            if (r.status == 401) { closeSocket(); throw new IOException("reauth"); }
            return r;
        }
        if (!probed) {
            Resp p = post(new byte[0], null);
            probed = true;
            if (p.status == 401) readOffers(p);
            else if (p.status == 200) scheme = "none";
            else throw statusError(p);
            if (p.close) open();
        }
        Resp r = null;
        boolean triedBasic = false;
        if ("none".equals(scheme)) {
            r = post(body, null);
        } else {
            if (offeredBasic && !"ntlm".equals(scheme)) {
                triedBasic = true;
                r = post(body, basicHeader());
                if (r.status == 401) { r = null; if (offeredNtlm) open(); }
                else scheme = "basic";
            }
            if (r == null) {
                if (!offeredNtlm) {
                    if (offeredOther && !offeredBasic) throw new EwsException("authscheme", "Chi ho tro Basic va NTLM");
                    throw new AuthException("401");
                }
                if (sock == null) open();
                r = ntlm(body);
                if (r == null) r = post(body, null);
                else if (r.status != 401) scheme = "ntlm";
            }
        }
        if (r.status == 401) throw new AuthException("401");
        authed = true;
        return r;
    }

    // ------------------------------------------------------------------ SOAP
    private static final String NS = "xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\" "
            + "xmlns:t=\"http://schemas.microsoft.com/exchange/services/2006/types\" "
            + "xmlns:m=\"http://schemas.microsoft.com/exchange/services/2006/messages\"";

    private static String envelope(String body) { return envelope(body, "Exchange2010_SP2"); }

    private static String envelope(String body, String version) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><soap:Envelope " + NS + "><soap:Header>"
                + "<t:RequestServerVersion Version=\"" + version + "\"/></soap:Header><soap:Body>" + body + "</soap:Body></soap:Envelope>";
    }

    /** Goi EWS, tu thu lai mot lan neu ket noi giu san da het han. Tra ve noi dung phan hoi (da kiem tra loi). */
    private String call(String bodyXml, boolean retry) throws IOException { return call(bodyXml, retry, "Exchange2010_SP2"); }

    private String call(String bodyXml, boolean retry, String version) throws IOException {
        byte[] data = envelope(bodyXml, version).getBytes(StandardCharsets.UTF_8);
        Resp r;
        try {
            r = sendAuthed(data);
        } catch (AuthException e) {
            throw e;
        } catch (EwsException e) {
            throw e;
        } catch (javax.net.ssl.SSLException e) {
            throw e;
        } catch (IOException e) {
            if (!retry) throw e;
            closeSocket();
            r = sendAuthed(data);
        }
        String text = new String(r.body, StandardCharsets.UTF_8);
        if (r.status != 200) {
            String code = firstTag(text, "ResponseCode");
            if (code.isEmpty()) code = "http" + r.status;
            throw new EwsException(code, firstTag(text, "MessageText"));
        }
        checkClass(text);
        return text;
    }

    private static final Pattern ERR = Pattern.compile("ResponseClass=\"Error\"");

    private static void checkClass(String text) throws IOException {
        // phan hoi thanh cong co the rat lon (thu kem tep): chi can xem ResponseClass dau tien
        int cut = Math.min(text.length(), 6000);
        if (ERR.matcher(text.substring(0, cut)).find()) {
            String code = firstTag(text.substring(0, cut), "ResponseCode");
            String msg = firstTag(text.substring(0, cut), "MessageText");
            throw new EwsException(code.isEmpty() ? "error" : code, msg);
        }
    }

    static String firstTag(String text, String name) {
        Matcher m = Pattern.compile("<(?:[A-Za-z0-9_]+:)?" + name + "(?:\\s[^>]*)?>([^<]*)<").matcher(text);
        return m.find() ? unescape(m.group(1)) : "";
    }

    private static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static Document dom(String xml) throws IOException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception e) { }
            DocumentBuilder b = f.newDocumentBuilder();
            return b.parse(new org.xml.sax.InputSource(new java.io.StringReader(xml)));
        } catch (Exception e) { throw new IOException("xml: " + e.getMessage()); }
    }

    private static List<Element> byLocal(Node root, String local) {
        List<Element> l = new ArrayList<Element>();
        NodeList nl = ((root instanceof Document) ? ((Document) root).getDocumentElement() : (Element) root).getElementsByTagNameNS("*", local);
        for (int i = 0; i < nl.getLength(); i++) l.add((Element) nl.item(i));
        return l;
    }

    private static String childText(Element e, String local) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && local.equals(((Element) n).getLocalName())) return ((Element) n).getTextContent().trim();
        }
        return "";
    }

    // ------------------------------------------------------------------ thao tac
    /** Thu ket noi + dang nhap: tra ve tong so thu trong Hop thu den. */
    public int ping() throws IOException {
        String x = call("<m:GetFolder><m:FolderShape><t:BaseShape>Default</t:BaseShape></m:FolderShape>"
                + "<m:FolderIds><t:DistinguishedFolderId Id=\"inbox\"/></m:FolderIds></m:GetFolder>", true);
        String n = firstTag(x, "TotalCount");
        try { return Integer.parseInt(n.trim()); } catch (NumberFormatException e) { return -1; }
    }

    /** Thu trong Hop thu den, moi nhat truoc, toi da max thu. */
    public Listing list(int max) throws IOException {
        Listing out = new Listing();
        int offset = 0;
        while (out.items.size() < max) {
            int page = Math.min(100, max - out.items.size());
            String x = call("<m:FindItem Traversal=\"Shallow\"><m:ItemShape><t:BaseShape>IdOnly</t:BaseShape><t:AdditionalProperties>"
                    + "<t:FieldURI FieldURI=\"item:DateTimeReceived\"/><t:FieldURI FieldURI=\"item:Size\"/><t:FieldURI FieldURI=\"message:IsRead\"/>"
                    + "</t:AdditionalProperties></m:ItemShape>"
                    + "<m:IndexedPageItemView MaxEntriesReturned=\"" + page + "\" Offset=\"" + offset + "\" BasePoint=\"Beginning\"/>"
                    + "<m:SortOrder><t:FieldOrder Order=\"Descending\"><t:FieldURI FieldURI=\"item:DateTimeReceived\"/></t:FieldOrder></m:SortOrder>"
                    + "<m:ParentFolderIds><t:DistinguishedFolderId Id=\"inbox\"/></m:ParentFolderIds></m:FindItem>", true);
            Document d = dom(x);
            int got = 0;
            boolean last = true;
            for (Element rf : byLocal(d, "RootFolder")) {
                try { out.total = Integer.parseInt(rf.getAttribute("TotalItemsInView")); } catch (NumberFormatException e) { }
                last = !"false".equalsIgnoreCase(rf.getAttribute("IncludesLastItemInRange"));
                for (Node n = rf.getFirstChild(); n != null; n = n.getNextSibling()) {
                    if (!(n instanceof Element) || !"Items".equals(((Element) n).getLocalName())) continue;
                    for (Node it = n.getFirstChild(); it != null; it = it.getNextSibling()) {
                        if (!(it instanceof Element)) continue;
                        Element e = (Element) it;
                        Item item = new Item();
                        for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) {
                            if (c instanceof Element && "ItemId".equals(((Element) c).getLocalName())) item.id = ((Element) c).getAttribute("Id");
                        }
                        if (item.id.isEmpty()) continue;
                        String dt = childText(e, "DateTimeReceived");
                        if (!dt.isEmpty()) { try { item.date = java.time.Instant.parse(dt).toEpochMilli(); } catch (Exception ex) { } }
                        try { item.size = Long.parseLong(childText(e, "Size")); } catch (NumberFormatException ex) { }
                        item.read = "true".equalsIgnoreCase(childText(e, "IsRead"));
                        out.items.add(item);
                        got++;
                    }
                }
            }
            offset += got;
            if (got == 0 || last) break;
        }
        return out;
    }

    private static final Pattern MIME_OPEN = Pattern.compile("<(?:[A-Za-z0-9_]+:)?MimeContent(?:\\s[^>]*)?>");
    private static final Pattern MIME_CLOSE = Pattern.compile("</(?:[A-Za-z0-9_]+:)?MimeContent>");

    /** Toan bo thu dang MIME (RFC 822) lay tu may chu. */
    public byte[] mime(String id) throws IOException {
        String x = call("<m:GetItem><m:ItemShape><t:BaseShape>IdOnly</t:BaseShape><t:IncludeMimeContent>true</t:IncludeMimeContent></m:ItemShape>"
                + "<m:ItemIds><t:ItemId Id=\"" + esc(id) + "\"/></m:ItemIds></m:GetItem>", true);
        Matcher o = MIME_OPEN.matcher(x);
        if (!o.find()) throw new EwsException("nomime", "");
        Matcher c = MIME_CLOSE.matcher(x);
        if (!c.find(o.end())) throw new EwsException("nomime", "");
        String b64 = x.substring(o.end(), c.start()).replaceAll("\\s", "");
        try { return Base64.getDecoder().decode(b64); } catch (IllegalArgumentException e) { throw new EwsException("nomime", "base64"); }
    }

    /** Chi phan dau (cac tieu de thu) cua thu lon, dang chuoi ISO-8859-1 giong ket qua TOP cua POP3. */
    public String headers(String id) throws IOException {
        String x = call("<m:GetItem><m:ItemShape><t:BaseShape>IdOnly</t:BaseShape><t:AdditionalProperties>"
                + "<t:FieldURI FieldURI=\"item:InternetMessageHeaders\"/></t:AdditionalProperties></m:ItemShape>"
                + "<m:ItemIds><t:ItemId Id=\"" + esc(id) + "\"/></m:ItemIds></m:GetItem>", true);
        Document d = dom(x);
        StringBuilder sb = new StringBuilder();
        for (Element h : byLocal(d, "InternetMessageHeader")) {
            String name = h.getAttribute("HeaderName");
            if (name.isEmpty()) continue;
            String v = h.getTextContent();
            boolean ascii = true;
            for (int i = 0; i < v.length(); i++) if (v.charAt(i) > 126) { ascii = false; break; }
            if (!ascii) v = new String(v.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
            sb.append(name).append(": ").append(v.replace("\r", "").replace("\n", "\r\n ")).append("\r\n");
        }
        sb.append("\r\n");
        return sb.toString();
    }

    /** Gui mot thu da dung san (MIME, chi ASCII). Luu ban sao vao Thu da gui. Khong tu thu lai de khong gui trung. */
    public void sendMail(byte[] mime) throws IOException {
        String b64 = Base64.getEncoder().encodeToString(mime);
        call("<m:CreateItem MessageDisposition=\"SendAndSaveCopy\"><m:SavedItemFolderId><t:DistinguishedFolderId Id=\"sentitems\"/></m:SavedItemFolderId>"
                + "<m:Items><t:Message><t:MimeContent CharacterSet=\"UTF-8\">" + b64 + "</t:MimeContent></t:Message></m:Items></m:CreateItem>", false);
    }

    // ------------------------------------------------------------------ cac thu muc khac
    public static final class Row { public String id = ""; public String subject = ""; public String who = ""; public String date = ""; }

    private static String dist(String id) { return "<t:DistinguishedFolderId Id=\"" + id + "\"/>"; }

    /** key: drafts | sentitems | deleteditems | inbox | archive. Tra ve the XML tro toi thu muc. */
    public String folder(String key) throws IOException {
        if (!"archive".equals(key)) return dist(key);
        for (String name : new String[]{"Archive", "L\u01b0u tr\u1eef"}) {
            Document d = dom(call("<m:FindFolder Traversal=\"Shallow\"><m:FolderShape><t:BaseShape>IdOnly</t:BaseShape></m:FolderShape>"
                    + "<m:Restriction><t:IsEqualTo><t:FieldURI FieldURI=\"folder:DisplayName\"/><t:FieldURIOrConstant><t:Constant Value=\"" + name
                    + "\"/></t:FieldURIOrConstant></t:IsEqualTo></m:Restriction><m:ParentFolderIds>" + dist("msgfolderroot") + "</m:ParentFolderIds></m:FindFolder>", true));
            for (Element f : byLocal(d, "FolderId")) return "<t:FolderId Id=\"" + esc(f.getAttribute("Id")) + "\"/>";
        }
        throw new IOException("H\u1ed9p th\u01b0 ch\u01b0a c\u00f3 th\u01b0 m\u1ee5c L\u01b0u tr\u1eef (Archive).");
    }

    public List<Row> rows(String key, int max) throws IOException {
        Document d = dom(call("<m:FindItem Traversal=\"Shallow\"><m:ItemShape><t:BaseShape>IdOnly</t:BaseShape><t:AdditionalProperties>"
                + "<t:FieldURI FieldURI=\"item:Subject\"/><t:FieldURI FieldURI=\"item:DateTimeReceived\"/><t:FieldURI FieldURI=\"item:DisplayTo\"/><t:FieldURI FieldURI=\"message:From\"/>"
                + "</t:AdditionalProperties></m:ItemShape><m:IndexedPageItemView MaxEntriesReturned=\"" + max + "\" Offset=\"0\" BasePoint=\"Beginning\"/>"
                + "<m:SortOrder><t:FieldOrder Order=\"Descending\"><t:FieldURI FieldURI=\"item:DateTimeReceived\"/></t:FieldOrder></m:SortOrder>"
                + "<m:ParentFolderIds>" + folder(key) + "</m:ParentFolderIds></m:FindItem>", true));
        List<Row> out = new ArrayList<Row>();
        for (Element id : byLocal(d, "ItemId")) {
            Element e = (Element) id.getParentNode();
            Row r = new Row();
            r.id = id.getAttribute("Id");
            r.subject = childText(e, "Subject");
            r.date = childText(e, "DateTimeReceived");
            boolean mine = "sentitems".equals(key) || "drafts".equals(key);
            org.w3c.dom.NodeList names = e.getElementsByTagNameNS("*", "Name");
            r.who = mine ? "T\u1edbi: " + childText(e, "DisplayTo") : names.getLength() > 0 ? names.item(0).getTextContent() : "";
            out.add(r);
        }
        return out;
    }

    public void move(String id, String key) throws IOException {
        call("<m:MoveItem><m:ToFolderId>" + folder(key) + "</m:ToFolderId><m:ItemIds><t:ItemId Id=\"" + esc(id) + "\"/></m:ItemIds></m:MoveItem>", false);
    }

    // ------------------------------------------------------------------ danh ba va lich (chi doc)
    public static final class Contact {
        public String id = "";
        public String name = "";
        public String company = "";
        public String title = "";
        public List<String> emails = new ArrayList<String>();
        public List<String> phones = new ArrayList<String>();   // "Khoa<TAB>so dien thoai"
    }

    public static final class CalEvent {
        public String id = "";
        public String subject = "";
        public String location = "";
        public long start;
        public long end;
        public boolean allDay;
    }

    private static Element childEl(Element e, String local) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && local.equals(((Element) n).getLocalName())) return (Element) n;
        }
        return null;
    }

    private List<String> contactIds(int max) throws IOException {
        List<String> ids = new ArrayList<String>();
        int offset = 0;
        while (ids.size() < max) {
            int page = Math.min(100, max - ids.size());
            String x = call("<m:FindItem Traversal=\"Shallow\"><m:ItemShape><t:BaseShape>IdOnly</t:BaseShape></m:ItemShape>"
                    + "<m:IndexedPageItemView MaxEntriesReturned=\"" + page + "\" Offset=\"" + offset + "\" BasePoint=\"Beginning\"/>"
                    + "<m:ParentFolderIds><t:DistinguishedFolderId Id=\"contacts\"/></m:ParentFolderIds></m:FindItem>", true);
            Document d = dom(x);
            int got = 0;
            boolean last = true;
            for (Element rf : byLocal(d, "RootFolder")) {
                last = !"false".equalsIgnoreCase(rf.getAttribute("IncludesLastItemInRange"));
                for (Element it : byLocal(rf, "ItemId")) {
                    String id = it.getAttribute("Id");
                    if (!id.isEmpty()) { ids.add(id); got++; }
                }
            }
            offset += got;
            if (got == 0 || last) break;
        }
        return ids;
    }

    /** Danh ba trong thu muc Contacts cua hop thu (toi da max lien he). */
    public List<Contact> contacts(int max) throws IOException {
        List<String> ids = contactIds(max);
        List<Contact> out = new ArrayList<Contact>();
        for (int i = 0; i < ids.size(); i += 50) {
            StringBuilder sb = new StringBuilder();
            for (int j = i; j < Math.min(ids.size(), i + 50); j++) sb.append("<t:ItemId Id=\"").append(esc(ids.get(j))).append("\"/>");
            String x = call("<m:GetItem><m:ItemShape><t:BaseShape>AllProperties</t:BaseShape></m:ItemShape><m:ItemIds>" + sb + "</m:ItemIds></m:GetItem>", true);
            Document d = dom(x);
            for (Element c : byLocal(d, "Contact")) {
                Element ii = childEl(c, "ItemId");
                if (ii == null) continue;
                Contact k = new Contact();
                k.id = ii.getAttribute("Id");
                k.name = childText(c, "DisplayName");
                k.company = childText(c, "CompanyName");
                k.title = childText(c, "JobTitle");
                Element em = childEl(c, "EmailAddresses");
                if (em != null) {
                    for (Node n = em.getFirstChild(); n != null; n = n.getNextSibling()) {
                        if (!(n instanceof Element)) continue;
                        String a = ((Element) n).getTextContent().trim();
                        if (a.regionMatches(true, 0, "smtp:", 0, 5)) a = a.substring(5).trim();
                        if (a.indexOf('@') > 0 && a.indexOf(' ') < 0) k.emails.add(a);
                    }
                }
                Element ph = childEl(c, "PhoneNumbers");
                if (ph != null) {
                    for (Node n = ph.getFirstChild(); n != null; n = n.getNextSibling()) {
                        if (!(n instanceof Element)) continue;
                        String v = ((Element) n).getTextContent().trim();
                        if (!v.isEmpty()) k.phones.add(((Element) n).getAttribute("Key") + "\t" + v);
                    }
                }
                if (!k.id.isEmpty()) out.add(k);
            }
        }
        return out;
    }

    /** Anh dai dien (JPEG/PNG) cua mot dia chi email tren may chu Exchange (2013 tro len); null neu khong co anh. */
    public byte[] userPhoto(String email) throws IOException {
        String x = call("<m:GetUserPhoto><m:Email>" + esc(email) + "</m:Email><m:SizeRequested>HR96x96</m:SizeRequested></m:GetUserPhoto>", true, "Exchange2013");
        String b = firstTag(x, "PictureData").replaceAll("\\s", "");
        if (b.isEmpty()) return null;
        try { return Base64.getDecoder().decode(b); } catch (IllegalArgumentException e) { return null; }
    }

    public static final class Person {
        public String name = "";
        public String email = "";
    }

    /** Tim trong danh ba chung cua cong ty (Global Address List) va danh ba ca nhan theo ten / bi danh (giong Edison Mail). */
    public List<Person> resolveNames(String query) throws IOException {
        List<Person> out = new ArrayList<Person>();
        String x;
        try {
            x = call("<m:ResolveNames ReturnFullContactData=\"false\" SearchScope=\"ActiveDirectoryContacts\"><m:UnresolvedEntry>"
                    + esc(query) + "</m:UnresolvedEntry></m:ResolveNames>", true);
        } catch (EwsException e) {
            if (e.code != null && e.code.startsWith("ErrorNameResolution")) return out;
            throw e;
        }
        Document d = dom(x);
        for (Element mb : byLocal(d, "Mailbox")) {
            String a = childText(mb, "EmailAddress");
            String r = childText(mb, "RoutingType");
            if (a.indexOf('@') <= 0 || (!r.isEmpty() && !"SMTP".equalsIgnoreCase(r))) continue;
            Person pe = new Person();
            pe.name = childText(mb, "Name");
            pe.email = a;
            out.add(pe);
        }
        return out;
    }

    private static long parseTime(String s) {
        return java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli();
    }

    /** Cac su kien lich trong khoang [fromMs, toMs] (lich lap lai duoc tach thanh tung lan). Bo qua su kien da huy. */
    public List<CalEvent> calendar(long fromMs, long toMs, int max) throws IOException {
        String a = java.time.Instant.ofEpochSecond(fromMs / 1000L).toString();
        String b = java.time.Instant.ofEpochSecond(toMs / 1000L).toString();
        String x = call("<m:FindItem Traversal=\"Shallow\"><m:ItemShape><t:BaseShape>IdOnly</t:BaseShape><t:AdditionalProperties>"
                + "<t:FieldURI FieldURI=\"item:Subject\"/><t:FieldURI FieldURI=\"calendar:Start\"/><t:FieldURI FieldURI=\"calendar:End\"/>"
                + "<t:FieldURI FieldURI=\"calendar:IsAllDayEvent\"/><t:FieldURI FieldURI=\"calendar:Location\"/><t:FieldURI FieldURI=\"calendar:IsCancelled\"/>"
                + "</t:AdditionalProperties></m:ItemShape>"
                + "<m:CalendarView MaxEntriesReturned=\"" + max + "\" StartDate=\"" + a + "\" EndDate=\"" + b + "\"/>"
                + "<m:ParentFolderIds><t:DistinguishedFolderId Id=\"calendar\"/></m:ParentFolderIds></m:FindItem>", true);
        Document d = dom(x);
        List<CalEvent> out = new ArrayList<CalEvent>();
        for (Element e : byLocal(d, "CalendarItem")) {
            if ("true".equalsIgnoreCase(childText(e, "IsCancelled"))) continue;
            Element ii = childEl(e, "ItemId");
            if (ii == null) continue;
            CalEvent ev = new CalEvent();
            ev.id = ii.getAttribute("Id");
            if (ev.id.isEmpty()) continue;
            ev.subject = childText(e, "Subject");
            ev.location = childText(e, "Location");
            ev.allDay = "true".equalsIgnoreCase(childText(e, "IsAllDayEvent"));
            try {
                ev.start = parseTime(childText(e, "Start"));
                ev.end = parseTime(childText(e, "End"));
            } catch (Exception ex) { continue; }
            out.add(ev);
        }
        return out;
    }

    // ------------------------------------------------------------------ nhan bao thu moi (streaming)
    public interface StreamListener {
        /** Co thu moi trong Hop thu den. */
        void onNewMail();
        /** Goi moi khi nhan duoc du lieu tu may chu (ke ca nhip tim), de lam viec dinh ky. */
        void tick();
        /** true = dung lai. */
        boolean stopped();
    }

    private static final Pattern NEW_MAIL = Pattern.compile("<(?:[A-Za-z0-9_]+:)?NewMailEvent[\\s>/]");

    /** Ngat ket noi dang cho (goi tu luong khac de dung stream). */
    public void abort() { closeSocket(); }

    /**
     * Dang ky nhan bao thu moi cua Hop thu den (EWS streaming) va giu ket noi: moi thu moi se goi onNewMail().
     * Ket noi het han thi tu noi lai voi cung dang ky. Nem loi khi mat ket noi hoac dang ky khong con hieu luc.
     */
    public void stream(int minutes, StreamListener l) throws IOException {
        String res = call("<m:Subscribe><m:StreamingSubscriptionRequest SubscribeToAllFolders=\"false\"><t:FolderIds>"
                + "<t:DistinguishedFolderId Id=\"inbox\"/></t:FolderIds><t:EventTypes><t:EventType>NewMailEvent</t:EventType></t:EventTypes>"
                + "</m:StreamingSubscriptionRequest></m:Subscribe>", true);
        String sub = firstTag(res, "SubscriptionId");
        if (sub.isEmpty()) throw new EwsException("nosubscription", "");
        int mins = Math.max(1, Math.min(30, minutes));
        while (!l.stopped()) {
            if (sock == null || !authed) ping();
            byte[] data = envelope("<m:GetStreamingEvents><m:SubscriptionIds><t:SubscriptionId>" + esc(sub)
                    + "</t:SubscriptionId></m:SubscriptionIds><m:ConnectionTimeout>" + mins + "</m:ConnectionTimeout></m:GetStreamingEvents>")
                    .getBytes(StandardCharsets.UTF_8);
            writeReq(data, "basic".equals(scheme) ? basicHeader() : null);
            Resp head = readHead();
            if (head.status == 401) { closeSocket(); throw new IOException("reauth"); }
            if (head.status != 200) { readBody(head); throw statusError(head); }
            pump(l);
        }
    }

    /** Doc cac khoi (chunk) cua mot phan hoi GetStreamingEvents cho den khi may chu dong phan hoi hoac stopped(). */
    private void pump(StreamListener l) throws IOException {
        sock.setSoTimeout(150000);
        StringBuilder sb = new StringBuilder();
        try {
            while (!l.stopped()) {
                String sz = line().trim();
                int sc = sz.indexOf(';');
                if (sc >= 0) sz = sz.substring(0, sc).trim();
                int n;
                try { n = Integer.parseInt(sz, 16); } catch (NumberFormatException e) { throw new IOException("bad-chunk"); }
                if (n == 0) { while (!line().isEmpty()) { } return; }
                if (n > 8_000_000) throw new IOException("too-big");
                byte[] buf = new byte[n];
                readFully(buf, n);
                line();
                sb.append(new String(buf, StandardCharsets.UTF_8));
                String all = sb.toString();
                if (all.contains("ResponseClass=\"Error\"")) {
                    String code = firstTag(all, "ResponseCode");
                    throw new EwsException(code.isEmpty() ? "error" : code, firstTag(all, "MessageText"));
                }
                Matcher m = NEW_MAIL.matcher(all);
                int last = -1;
                while (m.find()) last = m.end();
                if (last >= 0) sb.delete(0, last);
                else if (sb.length() > 4096) sb.delete(0, sb.length() - 512);
                if (last >= 0) l.onNewMail();
                l.tick();
            }
        } finally {
            try { if (sock != null) sock.setSoTimeout(60000); } catch (Exception e) { }
        }
    }
}
