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

/** 로컬 실습 서버. 정해진 정적 파일만 제공하고 관리자 API는 세션을 검사한 뒤 처리한다. */
public final class Server implements AutoCloseable {
    /**
     * 로그인한 관리자의 세션.
     *
     * @param id 관리자 아이디
     * @param expires 만료 시각
     */
    private record Session(String id, Instant expires) {}
    /** 세션 토큰별 로그인 정보. */
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    /** 요청을 처리하는 스레드 4개. */
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    /** 이 컴퓨터에서만 접속할 수 있는 HTTP 서버. */
    private final HttpServer http;
    /** 관리자 로그인 검사. */
    private final AdminAuthController auth;
    /** 주문 조회와 상태 변경. */
    private final OrderController orders;
    /** 세션 만료를 계산하는 시계. 시험에서는 바꿔 넣는다. */
    private final Clock clock;
    /** 메뉴 조회. */
    private final MenuDao menus;
    /** 손님 화면 언어팩. */
    private final LanguagePack languages;
    /** 점주 메뉴 관리. */
    private final MenuAdminController menuAdmin;
    /** 매출 집계. */
    private final SalesDao sales;
    /** 음료 추천. */
    private final RecommendController recommend;
    /** 결제와 주문 저장. */
    private final CheckoutController checkout;
    /** 모의 결제 API. */
    private final MockPaymentApi payment;

    /**
     * 포트 0을 주면 통합 시험용 빈 포트를 배정한다.
     *
     * @param db 사용할 데이터베이스
     * @param port 접속 포트
     * @param clock 세션 만료에 쓰는 시계
     * @throws IOException 언어팩을 읽지 못하거나 서버를 열지 못한 경우
     */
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

    /**
     * 브라우저 접속 주소.
     *
     * @return 포트를 포함한 주소
     */
    public String url() { return "http://127.0.0.1:" + http.getAddress().getPort(); }

    /** 웹 서버와 결제 서버 및 스레드를 정리한다. */
    @Override public void close() { http.stop(0); payment.close(); pool.shutdownNow(); }

    /**
     * 본문과 형식을 지정해 응답한다.
     *
     * @param x HTTP 요청과 응답
     * @param code 상태 코드
     * @param type 본문 형식
     * @param body 응답 본문
     * @throws IOException 응답을 보내지 못한 경우
     */
    private static void send(HttpExchange x, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(UTF_8);
        x.getResponseHeaders().set("Content-Type", type + "; charset=UTF-8");
        x.sendResponseHeaders(code, bytes.length);
        x.getResponseBody().write(bytes);
    }

    /**
     * 안내 문구를 일반 텍스트로 응답한다.
     *
     * @param x HTTP 요청과 응답
     * @param code 상태 코드
     * @param text 안내 문구
     * @throws IOException 응답을 보내지 못한 경우
     */
    private static void reply(HttpExchange x, int code, String text) throws IOException {
        send(x, code, "text/plain", text);
    }

    /**
     * 모든 요청에 보안 헤더를 붙이고 예외를 상태 코드로 바꾼다. 입력 오류는 400, 저장소 오류는 500이다.
     *
     * @param x HTTP 요청과 응답
     * @throws IOException 응답을 보내지 못한 경우
     */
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

    /**
     * 주소와 요청 방식에 따라 기능을 호출한다. 손님 기능과 로그인 및 로그아웃은 바로 처리하고 나머지 관리자 기능은 세션을 확인한 뒤 처리한다.
     *
     * @param x HTTP 요청과 응답
     * @throws IOException 요청을 읽거나 응답하지 못한 경우
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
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

    /**
     * 주문 하나를 관리자 화면에 보낼 JSON으로 바꾼다.
     *
     * @param o 주문
     * @return 주문 JSON 객체
     */
    private static String json(OrderDto o) {
        String menu = o.menu().replace("\\", "\\\\").replace("\"", "\\\"").replaceAll("\\p{Cntrl}", " ");
        return """
                {"id":%d,"menu":"%s","qty":%d,"type":"%s","time":"%s","status":"%s","total":%d,"method":%s,"items":%s}
                """.formatted(o.orderId(), menu, o.quantity(), o.diningType(), o.orderedAt(), o.status(),
                o.total(),Json.q(o.method()),o.itemsJson());
    }

    /**
     * 프로젝트 루트에서 실행한다. 선택 인자는 포트 번호이다.
     *
     * @param args 첫 번째 값은 포트 번호. 없으면 8085
     * @throws Exception 데이터베이스나 서버를 시작하지 못한 경우
     */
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