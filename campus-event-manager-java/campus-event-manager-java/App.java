// App.java - the Java backend for Campus Event & RSVP Manager.
// It does the same 3 jobs the Python version did:
//   1. Serves the HTML pages and the CSS/JS files.
//   2. Gives the JavaScript an "API" (URLs that return JSON).
//   3. Reads and writes the MySQL database.
// It uses only Java's built-in web server (com.sun.net.httpserver) and JDBC,
// so the ONLY thing to download is the MySQL driver jar.
// The frontend (HTML/CSS/JS) is exactly the same as before.

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class App {

    // ----- EDIT THIS: the login details you chose when installing MySQL -----
    static final String DB_URL = "jdbc:mysql://localhost:3306/campus_events";
    static final String DB_USER = "root";
    static final String DB_PASSWORD = "YOUR_MYSQL_PASSWORD";
    static final int PORT = 5000;

    static final List<String> CATEGORIES = List.of("Academic", "Technology", "Career", "Sports",
            "Entertainment", "Religious", "Social", "Other");

    // Remembers who is logged in: a random session id (stored in a browser cookie) -> user id.
    static final Map<String, Long> sessions = new ConcurrentHashMap<>();

    // An error we want to send back to the browser with a message, e.g. new AppError(400, "Wrong password").
    static class AppError extends RuntimeException {
        final int status;
        AppError(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    // ---------------------------------------------------------------
    // PART 1: Talking to MySQL (JDBC)
    // ---------------------------------------------------------------

    static Connection connect() throws SQLException {
        return DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
    }

    // Run a SELECT. Returns a list of rows; each row is a Map of column name -> value.
    // The ? signs in the SQL are filled from "params" safely (prevents SQL injection).
    static List<Map<String, Object>> query(String sql, Object... params) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            setParams(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                List<Map<String, Object>> rows = new ArrayList<>();
                ResultSetMetaData meta = rs.getMetaData();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        Object value = rs.getObject(i);
                        if (value instanceof byte[]) {
                            value = new String((byte[]) value, StandardCharsets.UTF_8);
                        }
                        row.put(meta.getColumnLabel(i), value);
                    }
                    rows.add(row);
                }
                return rows;
            }
        }
    }

    // Like query(), but returns only the first row (or null if there is none).
    static Map<String, Object> queryOne(String sql, Object... params) throws SQLException {
        List<Map<String, Object>> rows = query(sql, params);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // Run an INSERT / UPDATE / DELETE. Returns {newId, rowsChanged}.
    static long[] execute(String sql, Object... params) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            setParams(ps, params);
            int changed = ps.executeUpdate();     // auto-commit is on, so the change is saved
            long newId = 0;
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) newId = keys.getLong(1);
            }
            return new long[]{newId, changed};
        }
    }

    static void setParams(PreparedStatement ps, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            if (params[i] == null) ps.setNull(i + 1, Types.NULL);
            else ps.setObject(i + 1, params[i]);
        }
    }

    static long count(String sql) throws SQLException {
        return ((Number) queryOne(sql).get("n")).longValue();
    }

    // Reused for every event query: formats date/time as text and counts confirmed RSVPs.
    static final String EVENT_SELECT =
            "SELECT e.id, e.title, e.category, " +
            "DATE_FORMAT(e.event_date, '%Y-%m-%d') AS date, " +
            "TIME_FORMAT(e.event_time, '%H:%i') AS time, " +
            "e.location, e.organizer, e.description, e.max_attendees, " +
            "(SELECT COUNT(*) FROM rsvps r WHERE r.event_id = e.id AND r.status = 'confirmed') AS attendees " +
            "FROM events e";

    // ---------------------------------------------------------------
    // PART 2: Functions that do the real work.
    // If something is wrong they "throw new AppError(...)", which sends the message to the browser.
    // ---------------------------------------------------------------

    static long registerUser(String name, String email, String studentId, String password) throws SQLException {
        name = name.trim();
        email = email.trim().toLowerCase();
        studentId = studentId.trim();
        if (name.isEmpty() || email.isEmpty() || studentId.isEmpty() || password.isEmpty())
            throw new AppError(400, "Please fill in every field.");
        if (!email.contains("@")) throw new AppError(400, "Please enter a valid email address.");
        if (password.length() < 6) throw new AppError(400, "Password must be at least 6 characters.");
        if (queryOne("SELECT id FROM users WHERE email = ?", email) != null)
            throw new AppError(400, "That email is already registered.");
        if (queryOne("SELECT id FROM users WHERE student_id = ?", studentId) != null)
            throw new AppError(400, "That student ID is already registered.");

        return execute("INSERT INTO users (name, student_id, email, password, role) VALUES (?, ?, ?, ?, 'student')",
                name, studentId, email, password)[0];
    }

    // 'role' keeps student and admin logins separate. Returns the user's id.
    static long loginUser(String email, String password, String role) throws SQLException {
        Map<String, Object> user = queryOne("SELECT id, role FROM users WHERE email = ? AND password = ?",
                email.trim().toLowerCase(), password);
        if (user == null) throw new AppError(401, "Wrong email or password.");
        if (!user.get("role").equals(role)) throw new AppError(401, "This account cannot log in here.");
        return ((Number) user.get("id")).longValue();
    }

    static Map<String, Object> getEvent(long eventId) throws SQLException {
        return queryOne(EVENT_SELECT + " WHERE e.id = ?", eventId);
    }

    // Build the WHERE part of the query from whichever filters were used.
    static List<Map<String, Object>> filterEvents(String search, String category, String eventDate, boolean upcomingOnly)
            throws SQLException {
        List<String> conditions = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        if (!search.isEmpty()) {
            conditions.add("(e.title LIKE ? OR e.category LIKE ? OR e.location LIKE ?)");
            for (int i = 0; i < 3; i++) params.add("%" + search + "%");
        }
        if (!category.isEmpty()) {
            conditions.add("e.category = ?");
            params.add(category);
        }
        if (!eventDate.isEmpty()) {
            conditions.add("e.event_date = ?");
            params.add(eventDate);
        }
        if (upcomingOnly) conditions.add("e.event_date >= CURDATE()");

        String sql = EVENT_SELECT;
        if (!conditions.isEmpty()) sql += " WHERE " + String.join(" AND ", conditions);
        sql += " ORDER BY e.event_date, e.event_time";
        return query(sql, params.toArray());
    }

    // Check the admin's event form. Returns the cleaned fields.
    static Map<String, Object> cleanEventForm(Map<String, Object> form) {
        Map<String, Object> f = new HashMap<>();
        for (String key : new String[]{"title", "category", "date", "time", "location", "organizer", "description"}) {
            String value = str(form, key);
            if (value.isEmpty()) throw new AppError(400, "Please fill in: " + key + ".");
            f.put(key, value);
        }
        if (!CATEGORIES.contains(f.get("category"))) throw new AppError(400, "Please choose a valid category.");
        if (!((String) f.get("date")).matches("\\d{4}-\\d{2}-\\d{2}")) throw new AppError(400, "Please enter a valid date.");
        if (!((String) f.get("time")).matches("\\d{2}:\\d{2}(:\\d{2})?")) throw new AppError(400, "Please enter a valid time.");

        String max = str(form, "max_attendees");
        if (max.isEmpty()) {
            f.put("max_attendees", null);
        } else {
            if (!max.matches("\\d{1,9}") || Integer.parseInt(max) < 1)
                throw new AppError(400, "Maximum attendees must be a positive number (or left empty).");
            f.put("max_attendees", Integer.valueOf(max));
        }
        return f;
    }

    static Map<String, Object> createEvent(Map<String, Object> form) throws SQLException {
        Map<String, Object> f = cleanEventForm(form);
        long newId = execute("INSERT INTO events (title, category, event_date, event_time, location, organizer, " +
                        "description, max_attendees) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                f.get("title"), f.get("category"), f.get("date"), f.get("time"), f.get("location"),
                f.get("organizer"), f.get("description"), f.get("max_attendees"))[0];
        return getEvent(newId);
    }

    static Map<String, Object> updateEvent(long eventId, Map<String, Object> form) throws SQLException {
        Map<String, Object> f = cleanEventForm(form);
        if (getEvent(eventId) == null) throw new AppError(404, "Event not found.");
        execute("UPDATE events SET title=?, category=?, event_date=?, event_time=?, location=?, organizer=?, " +
                        "description=?, max_attendees=? WHERE id=?",
                f.get("title"), f.get("category"), f.get("date"), f.get("time"), f.get("location"),
                f.get("organizer"), f.get("description"), f.get("max_attendees"), eventId);
        return getEvent(eventId);
    }

    static void deleteEvent(long eventId) throws SQLException {
        // The RSVPs of this event are removed automatically (ON DELETE CASCADE in schema.sql).
        if (execute("DELETE FROM events WHERE id = ?", eventId)[1] == 0) throw new AppError(404, "Event not found.");
    }

    static void createRsvp(long eventId, long userId) throws SQLException {
        Map<String, Object> event = getEvent(eventId);
        if (event == null) throw new AppError(404, "Event not found.");
        if (queryOne("SELECT id FROM rsvps WHERE event_id = ? AND user_id = ?", eventId, userId) != null)
            throw new AppError(400, "You have already RSVP'd to this event.");
        Object max = event.get("max_attendees");
        if (max != null && ((Number) event.get("attendees")).longValue() >= ((Number) max).longValue())
            throw new AppError(400, "Sorry, this event is full.");
        execute("INSERT INTO rsvps (event_id, user_id, status) VALUES (?, ?, 'confirmed')", eventId, userId);
    }

    static void cancelRsvp(long eventId, long userId) throws SQLException {
        if (execute("DELETE FROM rsvps WHERE event_id = ? AND user_id = ?", eventId, userId)[1] == 0)
            throw new AppError(400, "You have not RSVP'd to this event.");
    }

    static List<Map<String, Object>> getEventAttendees(long eventId) throws SQLException {
        // JOIN matches each RSVP with the student who made it.
        return query("SELECT u.name, u.student_id, u.email, r.status FROM rsvps r " +
                "JOIN users u ON u.id = r.user_id WHERE r.event_id = ? ORDER BY u.name", eventId);
    }

    // ---------------------------------------------------------------
    // PART 3: Who is logged in? (cookie + sessions map)
    // ---------------------------------------------------------------

    static String getCookie(HttpExchange ex, String name) {
        String header = ex.getRequestHeaders().getFirst("Cookie");
        if (header == null) return null;
        for (String part : header.split(";")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length == 2 && pair[0].equals(name)) return pair[1];
        }
        return null;
    }

    static void logIn(HttpExchange ex, long userId) {
        String sessionId = UUID.randomUUID().toString();
        sessions.put(sessionId, userId);
        ex.getResponseHeaders().add("Set-Cookie", "sid=" + sessionId + "; Path=/; HttpOnly");
    }

    static void logOut(HttpExchange ex) {
        String sessionId = getCookie(ex, "sid");
        if (sessionId != null) sessions.remove(sessionId);
        ex.getResponseHeaders().add("Set-Cookie", "sid=; Path=/; Max-Age=0");
    }

    // The logged-in user (id, name, email, student_id, role) or null.
    static Map<String, Object> currentUser(HttpExchange ex) throws SQLException {
        String sessionId = getCookie(ex, "sid");
        if (sessionId == null || !sessions.containsKey(sessionId)) return null;
        return queryOne("SELECT id, name, email, student_id, role FROM users WHERE id = ?", sessions.get(sessionId));
    }

    static long idOf(Map<String, Object> user) {
        return ((Number) user.get("id")).longValue();
    }

    static void requireAdmin(HttpExchange ex) throws SQLException {
        Map<String, Object> user = currentUser(ex);
        if (user == null || !user.get("role").equals("admin")) throw new AppError(403, "Admin access only.");
    }

    static Map<String, Object> requireStudent(HttpExchange ex, String message) throws SQLException {
        Map<String, Object> user = currentUser(ex);
        if (user == null || !user.get("role").equals("student")) throw new AppError(401, message);
        return user;
    }

    // ---------------------------------------------------------------
    // PART 4: Routing - decide what to do for each URL
    // ---------------------------------------------------------------

    static void route(HttpExchange ex) throws Exception {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        // "/api/events/4/rsvp".split("/") -> ["", "api", "events", "4", "rsvp"]
        String[] p = path.split("/");

        // ----- CSS and JavaScript files -----
        if (path.startsWith("/static/")) {
            sendFile(ex, "static", path.substring("/static/".length()));
            return;
        }

        // ----- HTML pages -----
        if (method.equals("GET")) {
            String page = null;
            if (path.equals("/")) page = "index.html";
            else if (path.equals("/login")) page = "login.html";
            else if (path.equals("/register")) page = "register.html";
            else if (path.equals("/dashboard")) page = "student-dashboard.html";
            else if (path.equals("/admin/login")) page = "admin-login.html";
            else if (path.equals("/admin")) page = "admin-dashboard.html";
            else if (path.matches("/event/\\d+")) page = "event.html";
            if (page != null) {
                sendFile(ex, "templates", page);
                return;
            }
        }

        // ----- API: login, register, logout -----
        if (path.equals("/api/me")) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("user", currentUser(ex));          // null when nobody is logged in
            result.put("categories", CATEGORIES);
            sendJson(ex, 200, result);

        } else if (path.equals("/api/register") && method.equals("POST")) {
            Map<String, Object> body = readBody(ex);
            long id = registerUser(str(body, "name"), str(body, "email"), str(body, "student_id"), raw(body, "password"));
            logIn(ex, id);
            sendJson(ex, 200, Map.of("ok", true));

        } else if (path.equals("/api/login") && method.equals("POST")) {
            Map<String, Object> body = readBody(ex);
            logIn(ex, loginUser(str(body, "email"), raw(body, "password"), "student"));
            sendJson(ex, 200, Map.of("ok", true));

        } else if (path.equals("/api/admin/login") && method.equals("POST")) {
            Map<String, Object> body = readBody(ex);
            logIn(ex, loginUser(str(body, "email"), raw(body, "password"), "admin"));
            sendJson(ex, 200, Map.of("ok", true));

        } else if (path.equals("/api/logout") && method.equals("POST")) {
            logOut(ex);
            sendJson(ex, 200, Map.of("ok", true));

        // ----- API: events and RSVPs -----
        } else if (path.equals("/api/events") && method.equals("GET")) {
            Map<String, String> q = queryParams(ex);
            sendJson(ex, 200, filterEvents(q.getOrDefault("q", "").trim(), q.getOrDefault("category", ""),
                    q.getOrDefault("date", ""), "1".equals(q.get("upcoming"))));

        } else if (path.matches("/api/events/\\d+") && method.equals("GET")) {
            long eventId = Long.parseLong(p[3]);
            Map<String, Object> event = getEvent(eventId);
            if (event == null) throw new AppError(404, "Event not found.");
            Map<String, Object> user = currentUser(ex);
            boolean hasRsvp = user != null &&
                    queryOne("SELECT id FROM rsvps WHERE event_id = ? AND user_id = ?", eventId, idOf(user)) != null;
            sendJson(ex, 200, Map.of("event", event, "has_rsvp", hasRsvp));

        } else if (path.matches("/api/events/\\d+/rsvp") && method.equals("POST")) {
            Map<String, Object> user = requireStudent(ex, "Please log in as a student to RSVP.");
            createRsvp(Long.parseLong(p[3]), idOf(user));
            sendJson(ex, 200, Map.of("ok", true));

        } else if (path.matches("/api/events/\\d+/rsvp") && method.equals("DELETE")) {
            Map<String, Object> user = currentUser(ex);
            if (user == null) throw new AppError(401, "Please log in first.");
            cancelRsvp(Long.parseLong(p[3]), idOf(user));
            sendJson(ex, 200, Map.of("ok", true));

        } else if (path.equals("/api/dashboard") && method.equals("GET")) {
            Map<String, Object> user = requireStudent(ex, "Please log in.");
            List<Map<String, Object>> myEvents = query(EVENT_SELECT +
                    " JOIN rsvps mine ON mine.event_id = e.id WHERE mine.user_id = ? " +
                    "ORDER BY e.event_date, e.event_time", idOf(user));
            String today = LocalDate.now().toString();     // like "2026-10-11"
            int upcoming = 0;
            for (Map<String, Object> event : myEvents) {
                if (((String) event.get("date")).compareTo(today) >= 0) upcoming++;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("user", user);
            result.put("events_available", count("SELECT COUNT(*) AS n FROM events WHERE event_date >= CURDATE()"));
            result.put("my_rsvps", myEvents.size());
            result.put("upcoming", upcoming);
            result.put("my_events", myEvents);
            sendJson(ex, 200, result);

        // ----- API: admin only -----
        } else if (path.equals("/api/admin/stats") && method.equals("GET")) {
            requireAdmin(ex);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("total_events", count("SELECT COUNT(*) AS n FROM events"));
            result.put("total_students", count("SELECT COUNT(*) AS n FROM users WHERE role = 'student'"));
            result.put("total_rsvps", count("SELECT COUNT(*) AS n FROM rsvps"));
            result.put("upcoming_events", count("SELECT COUNT(*) AS n FROM events WHERE event_date >= CURDATE()"));
            sendJson(ex, 200, result);

        } else if (path.equals("/api/admin/events") && method.equals("POST")) {
            requireAdmin(ex);
            sendJson(ex, 200, createEvent(readBody(ex)));

        } else if (path.matches("/api/admin/events/\\d+") && method.equals("PUT")) {
            requireAdmin(ex);
            sendJson(ex, 200, updateEvent(Long.parseLong(p[4]), readBody(ex)));

        } else if (path.matches("/api/admin/events/\\d+") && method.equals("DELETE")) {
            requireAdmin(ex);
            deleteEvent(Long.parseLong(p[4]));
            sendJson(ex, 200, Map.of("ok", true));

        } else if (path.matches("/api/admin/events/\\d+/attendees") && method.equals("GET")) {
            requireAdmin(ex);
            List<Map<String, Object>> attendees = getEventAttendees(Long.parseLong(p[4]));
            sendJson(ex, 200, Map.of("attendees", attendees, "total", attendees.size()));

        } else {
            throw new AppError(404, "Not found.");
        }
    }

    // Every request goes through here. If anything goes wrong, send a JSON error.
    static void handle(HttpExchange ex) throws IOException {
        try {
            route(ex);
        } catch (AppError e) {
            sendJson(ex, e.status, Map.of("error", e.getMessage()));
        } catch (SQLException e) {
            e.printStackTrace();
            sendJson(ex, 500, Map.of("error", "Database error: " + e.getMessage()));
        } catch (Exception e) {
            e.printStackTrace();
            sendJson(ex, 500, Map.of("error", "Server error."));
        }
    }

    // ---------------------------------------------------------------
    // PART 5: Sending responses and reading requests
    // ---------------------------------------------------------------

    static void sendBytes(HttpExchange ex, int status, String contentType, byte[] bytes) throws IOException {
        ex.getResponseHeaders().add("Content-Type", contentType);
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }

    static void sendJson(HttpExchange ex, int status, Object data) throws IOException {
        sendBytes(ex, status, "application/json; charset=utf-8", toJson(data).getBytes(StandardCharsets.UTF_8));
    }

    // Send a file from the given folder (templates or static).
    static void sendFile(HttpExchange ex, String folder, String name) throws IOException {
        Path base = Paths.get(folder).toAbsolutePath().normalize();
        Path file = base.resolve(name).normalize();
        // Safety: never send files from outside the folder (e.g. "../App.java").
        if (!file.startsWith(base) || !Files.isRegularFile(file)) throw new AppError(404, "Not found.");

        String type = "application/octet-stream";
        if (name.endsWith(".html")) type = "text/html; charset=utf-8";
        else if (name.endsWith(".css")) type = "text/css; charset=utf-8";
        else if (name.endsWith(".js")) type = "application/javascript; charset=utf-8";
        sendBytes(ex, 200, type, Files.readAllBytes(file));
    }

    // Read the JSON the browser sent (e.g. {"email": "a@b.com", "password": "x"}) into a Map.
    static Map<String, Object> readBody(HttpExchange ex) throws IOException {
        String text = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (text.isEmpty()) return new HashMap<>();
        try {
            return new JsonReader(text).readObject();
        } catch (RuntimeException e) {
            throw new AppError(400, "Invalid request data.");
        }
    }

    // Read ?q=tech&category=Career from the URL.
    static Map<String, String> queryParams(HttpExchange ex) {
        Map<String, String> result = new HashMap<>();
        String rawQuery = ex.getRequestURI().getRawQuery();
        if (rawQuery == null) return result;
        for (String pair : rawQuery.split("&")) {
            String[] kv = pair.split("=", 2);
            result.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return result;
    }

    static String raw(Map<String, Object> map, String key) {      // value as text, not trimmed
        Object value = map.get(key);
        return value == null ? "" : value.toString();
    }

    static String str(Map<String, Object> map, String key) {      // value as text, trimmed
        return raw(map, key).trim();
    }

    // ---------------------------------------------------------------
    // PART 6: A tiny JSON writer and reader (Java has no built-in JSON support)
    // ---------------------------------------------------------------

    // Turn Maps, Lists, Strings, Numbers, Booleans and null into JSON text.
    static String toJson(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        if (value instanceof Map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!first) sb.append(",");
                first = false;
                sb.append(quote(entry.getKey().toString())).append(":").append(toJson(entry.getValue()));
            }
            return sb.append("}").toString();
        }
        if (value instanceof List) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Object item : (List<?>) value) {
                if (!first) sb.append(",");
                first = false;
                sb.append(toJson(item));
            }
            return sb.append("]").toString();
        }
        return quote(value.toString());
    }

    static String quote(String text) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append("\"").toString();
    }

    // Reads one flat JSON object like {"a": "text", "b": 5, "c": null}.
    static class JsonReader {
        final String s;
        int i = 0;

        JsonReader(String s) {
            this.s = s;
        }

        Map<String, Object> readObject() {
            Map<String, Object> map = new HashMap<>();
            skipSpaces();
            expect('{');
            skipSpaces();
            if (s.charAt(i) == '}') return map;
            while (true) {
                skipSpaces();
                String key = readString();
                skipSpaces();
                expect(':');
                skipSpaces();
                map.put(key, readValue());
                skipSpaces();
                if (s.charAt(i) == ',') {
                    i++;
                    continue;
                }
                expect('}');
                return map;
            }
        }

        Object readValue() {
            char c = s.charAt(i);
            if (c == '"') return readString();
            if (s.startsWith("true", i)) { i += 4; return true; }
            if (s.startsWith("false", i)) { i += 5; return false; }
            if (s.startsWith("null", i)) { i += 4; return null; }
            int start = i;
            while (i < s.length() && "+-.0123456789eE".indexOf(s.charAt(i)) >= 0) i++;
            if (start == i) throw new IllegalArgumentException("bad JSON");
            return Double.valueOf(s.substring(start, i));
        }

        String readString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                char next = s.charAt(i++);
                switch (next) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                        break;
                    default: sb.append(next);      // handles \" \\ and \/
                }
            }
        }

        void skipSpaces() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        void expect(char c) {
            if (s.charAt(i) != c) throw new IllegalArgumentException("bad JSON");
            i++;
        }
    }

    // ---------------------------------------------------------------
    // PART 7: Start the program
    // ---------------------------------------------------------------

    static void startServer() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 0);
        server.createContext("/", App::handle);
        server.start();
        System.out.println("Running on http://127.0.0.1:" + PORT + "  (press Ctrl+C to stop)");
    }

    public static void main(String[] args) throws Exception {
        // First check that MySQL is reachable, so you get a clear message if not.
        try (Connection c = connect()) {
            System.out.println("Connected to MySQL.");
        } catch (SQLException e) {
            System.out.println("Could not connect to MySQL: " + e.getMessage());
            System.out.println("Check: DB_PASSWORD at the top of App.java, that MySQL is running,");
            System.out.println("that you ran schema.sql, and that the driver jar is in the lib folder.");
            return;
        }
        startServer();
    }
}
