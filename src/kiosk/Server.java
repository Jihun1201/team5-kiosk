package kiosk;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import static java.nio.charset.StandardCharsets.UTF_8;

/** 로컬 실습 서버. 정적 파일을 제한하고 주문 API 앞에서 세션을 검사한다. */
public final class Server implements AutoCloseable {
    private record Session(String id, Instant expires) {}
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final HttpServer http;
    private final AdminAuthController auth;
    private final OrderController orders;
    private final Clock clock;
    private final MenuDao menus;
    private final LanguagePack languages;
    private final MenuAdminController menuAdmin;
    private final SalesDao sales;
    private final RecommendController recommend;
    private final CheckoutController checkout;
    private final MockPaymentApi payment;

    /** 포트 0을 주면 통합 시험용 빈 포트를 배정한다. */
    public Server(Database db, int port, Clock clock) throws IOException {
        languages=LanguagePack.load();
        this.clock = clock;
        auth = new AdminAuthController(new AdminDao(db));
        orders = new OrderController(new OrderDao(db));
        http = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        menus = new MenuDao(db);
        menuAdmin = new MenuAdminController(menus);
        sales = new SalesDao(db);
        recommend = new RecommendController(menus,new OrderDao(db));
        payment = new MockPaymentApi();
        checkout = new CheckoutController(db,new CartController(menus),payment);
        http.createContext("/", this::handle);
        http.setExecutor(pool);
        http.start();
    }

    /** 브라우저 접속 주소. */
    public String url() { return "http://127.0.0.1:" + http.getAddress().getPort(); }

    @Override public void close() { http.stop(0); payment.close(); pool.shutdownNow(); }

    private static void send(HttpExchange x, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(UTF_8);
        x.getResponseHeaders().set("Content-Type", type + "; charset=UTF-8");
        x.sendResponseHeaders(code, bytes.length);
        x.getResponseBody().write(bytes);
    }

    private static void reply(HttpExchange x, int code, String text) throws IOException {
        send(x, code, "text/plain", text);
    }

    private void handle(HttpExchange x) throws IOException {
        try {
            var h = x.getResponseHeaders();
            h.set("Cache-Control", "no-store");
            h.set("X-Content-Type-Options", "nosniff");
            h.set("Content-Security-Policy", "default-src 'self'; frame-ancestors 'none'; form-action 'self'");
            route(x);
        } catch (IllegalArgumentException e) {
            reply(x, 400, "입력값을 확인해 주세요.");
        } catch (SQLException e) {
            System.err.println("SQL state: " + e.getSQLState());
            reply(x, 500, "주문 저장소를 확인해 주세요.");
        } finally { x.close(); }
    }

    private void route(HttpExchange x) throws IOException, SQLException {
        String path = x.getRequestURI().getPath();
        boolean post = x.getRequestMethod().equals("POST");
        var headers = x.getRequestHeaders();
        if (!post && !x.getRequestMethod().equals("GET")) { reply(x, 405, "Method"); return; }
        if (post && (!"1".equals(headers.getFirst("X-Kiosk"))
                || (headers.containsKey("Origin") && !url().equals(headers.getFirst("Origin"))))) {
            reply(x, 403, "잘못된 요청입니다."); return;
        }
        if (!post && path.startsWith("/api/language/")) {
            send(x,200,"application/json",languages.select(path.substring("/api/language/".length())).json());
            return;
        }
        if (!post && Set.of("/", "/order", "/admin", "/style.css", "/app.js", "/shop.css", "/shop.js", "/manage.js", "/access.js", "/access.css").contains(path)) {
            String file=switch(path) {
                case "/", "/order" -> "/shop.html";
                case "/admin" -> "/index.html";
                default -> path;
            };
            String type = file.endsWith("html") ? "text/html" : file.endsWith("js") ? "text/javascript" : "text/css";
            send(x, 200, type, Files.readString(Path.of("web" + file)));
            return;
        }
        var form = new HashMap<String,String>();
        if (post) {
            byte[] input = x.getRequestBody().readNBytes(4097);
            if (input.length > 4096) { reply(x, 413, "요청이 너무 큽니다."); return; }
            for (String part : new String(input, UTF_8).split("&")) {
                String[] pair = part.split("=", 2);
                if (pair.length == 2) form.put(pair[0], URLDecoder.decode(pair[1], UTF_8));
            }
        }
        if (!post && path.equals("/api/menu")) {
            send(x,200,"application/json",menus.findAllMenus().stream().map(MenuDto::json)
                    .collect(Collectors.joining(",", "[", "]"))); return;
        }
        if (post && path.equals("/api/recommend")) {
            var keys=new LinkedHashSet<>(Arrays.asList(form.getOrDefault("keys","").split(",",-1)));
            var list=recommend.recommend(form.getOrDefault("range",""),keys);
            send(x,200,"application/json",list.stream().map(RecommendDto::json)
                    .collect(Collectors.joining(",", "[", "]"))); return;
        }
        if (post && (path.equals("/api/checkout") || path.equals("/api/ticket"))) {
            var result=path.equals("/api/checkout") ? checkout.checkout(form)
                    : checkout.ticket(form.getOrDefault("key",""));
            send(x,result.code(),result.code()==200?"application/json":"text/plain",result.body()); return;
        }
        String token = Arrays.stream(Objects.toString(headers.getFirst("Cookie"), "").split(";"))
                .map(String::trim).filter(c -> c.startsWith("kiosk="))
                .map(c -> c.substring(6)).findFirst().orElse("");
        sessions.values().removeIf(s -> !s.expires().isAfter(clock.instant()));
        String flags = "; Path=/; HttpOnly; SameSite=Strict";
        if (post && path.equals("/api/login")) {
            String id = form.get("id");
            if (!auth.login(id, form.get("pw"))) {
                reply(x, 401, "아이디 또는 비밀번호를 확인해 주세요."); return;
            }
            sessions.remove(token);
            String key = UUID.randomUUID().toString();
            sessions.put(key, new Session(id, clock.instant().plusSeconds(1800)));
            x.getResponseHeaders().set("Set-Cookie", "kiosk=" + key + flags);
            reply(x, 200, "OK"); return;
        }
        if (post && path.equals("/api/logout")) {
            sessions.remove(token);
            x.getResponseHeaders().set("Set-Cookie", "kiosk=; Max-Age=0" + flags);
            reply(x, 200, "OK"); return;
        }
        Session s = sessions.get(token);
        if (s == null) { reply(x, 401, "다시 로그인해 주세요."); return; }

        if (post && path.equals("/api/manage-menu")) {
            // 승인 처리 도중 메뉴 가격이나 판매 상태가 바뀌지 않게 한다.
            boolean ok;
            synchronized (checkout) { ok=menuAdmin.change(form); }
            if (ok) reply(x,200,"OK");
            else if ("delete".equals(form.get("action")))
                reply(x,409,"진행 중인 주문이 있는 메뉴이거나 이미 삭제된 메뉴입니다. 주문 상태를 먼저 확인해 주세요.");
            else reply(x,409,"중복된 이름이거나 다른 화면에서 변경한 메뉴입니다. 목록을 다시 확인해 주세요.");
        } else if (post && path.equals("/api/sales")) {
            send(x,200,"application/json",sales.summary(form.getOrDefault("period",""),form.getOrDefault("date","")));
        } else if (!post && path.equals("/api/orders")) {
            send(x, 200, "application/json",
                    orders.getOrders().stream().map(Server::json).collect(Collectors.joining(",", "[", "]")));
        } else if (post && path.equals("/api/status")) {
            boolean ok = orders.changeStatus(Integer.parseInt(form.get("id")),
                    form.get("expected"), form.get("next"), s.id());
            if (ok) reply(x, 200, "OK");
            else reply(x, 409, "변경할 수 없습니다. 최신 주문 상태를 확인해 주세요.");
        } else reply(x, 404, "경로를 확인해 주세요.");
    }

    private static String json(OrderDto o) {
        String menu = o.menu().replace("\\", "\\\\").replace("\"", "\\\"").replaceAll("\\p{Cntrl}", " ");
        return """
                {"id":%d,"menu":"%s","qty":%d,"type":"%s","time":"%s","status":"%s","total":%d,"method":%s,"items":%s}
                """.formatted(o.orderId(), menu, o.quantity(), o.diningType(), o.orderedAt(), o.status(),
                o.total(),Json.q(o.method()),o.itemsJson());
    }

    /** 프로젝트 루트에서 실행한다. 선택 인자는 포트 번호이다. */
    public static void main(String[] args) throws Exception {
        int port = args.length == 0 ? 8085 : Integer.parseInt(args[0]);
        var db = new Database("jdbc:h2:./data/kiosk;DB_CLOSE_DELAY=-1");
        db.initialize();
        var server = new Server(db, port, Clock.systemUTC());
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        System.out.println("손님 화면:   " + server.url());
        System.out.println("관리자 화면: " + server.url() + "/admin");
        System.out.println("(종료: Ctrl+C)");
    }
}