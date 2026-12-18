package kiosk;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import java.util.concurrent.*;
import java.net.*;
import java.net.http.*;
import java.time.*;

/** 각 시험마다 독립된 메모리 DB와 포트를 할당한다. */
class KioskTest {
    private Database db;
    private OrderController orders;
    private AdminAuthController auth;
    private Server server;
    private HttpClient client;
    private final String login = "id=owner&pw=Cafe5!2026";
    private final String change = "id=107&expected=접수&next=준비중";

    @BeforeEach void prepare() throws Exception {
        db = new Database("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        db.initialize();
        orders = new OrderController(new OrderDao(db));
        auth = new AdminAuthController(new AdminDao(db));
    }

    @AfterEach void cleanup() throws Exception {
        if (server != null) server.close();
        try (var c = db.open()) { c.createStatement().execute("SHUTDOWN"); }
    }

    @Test void A01_validAccount() throws Exception {
        assertTrue(auth.login("owner","Cafe5!2026"));
        assertNotEquals("Cafe5!2026", new AdminDao(db).findById("owner").orElseThrow().passwordHash());
    }
    @Test void A02_badPassword() throws Exception { assertFalse(auth.login("owner","wrong")); }
    @Test void A03_unknownAccount() throws Exception { assertFalse(auth.login("guest","Cafe5!2026")); }
    @Test void A04_blank() throws Exception {
        assertFalse(auth.login(" ","Cafe5!2026"));
        assertFalse(auth.login("owner",""));
        assertFalse(auth.login(null,null));
    }
    @Test void O01_newestFirst() throws Exception {
        var rows = orders.getOrders();
        assertEquals(7, rows.size());
        assertEquals(107, rows.get(0).orderId());
        assertEquals("딸기 스무디", rows.get(0).menu());
        assertEquals(101, rows.get(6).orderId());
    }
    @Test void O02_flow() throws Exception {
        assertTrue(orders.changeStatus(107,"접수","준비중","owner"));
        assertEquals("준비중", orders.getOrders().get(0).status());
        assertTrue(orders.changeStatus(107,"준비중","완료","owner"));
        db.initialize();
        var row = orders.getOrders().get(0);
        assertEquals("완료", row.status());
        assertEquals("owner", row.updatedBy());
    }
    @Test void O03_skip() throws Exception {
        assertFalse(orders.changeStatus(107,"접수","완료","owner"));
        assertEquals("접수", orders.getOrders().get(0).status());
    }
    @Test void O04_reverseOrFinal() throws Exception {
        assertFalse(orders.changeStatus(103,"준비중","접수","owner"));
        assertFalse(orders.changeStatus(101,"완료","준비중","owner"));
    }
    @Test void O05_missing() throws Exception {
        assertFalse(orders.changeStatus(999,"접수","준비중","owner"));
    }
    @Test void O06_concurrent() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CyclicBarrier(2);
        Callable<Boolean> task = () -> {
            gate.await(3, TimeUnit.SECONDS);
            return orders.changeStatus(107,"접수","준비중","owner");
        };
        try {
            var a = pool.submit(task);
            var b = pool.submit(task);
            assertNotEquals(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
            assertEquals("준비중", orders.getOrders().get(0).status());
        } finally { pool.shutdownNow(); }
    }

    private void start(Clock clock) throws Exception {
        server = new Server(db, 0, clock);
        client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }
    private HttpResponse<String> call(String path, String body) throws Exception {
        var req = HttpRequest.newBuilder(URI.create(server.url()+"/api/"+path)).timeout(Duration.ofSeconds(6));
        if (body != null) req.header("X-Kiosk","1").POST(HttpRequest.BodyPublishers.ofString(body));
        return client.send(req.build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void I01_anonymous() throws Exception {
        start(Clock.systemUTC());
        assertEquals(401, call("orders",null).statusCode());
        assertEquals(401, call("status",change).statusCode());
        assertEquals(401, call("login","id=owner&pw=bad").statusCode());
    }
    @Test void I02_sessionAndLogout() throws Exception {
        start(Clock.systemUTC());
        assertEquals(200, call("login",login).statusCode());
        assertEquals(200, call("status",change).statusCode());
        assertEquals(409, call("status",change).statusCode());
        assertTrue(call("orders",null).body().contains("준비중"));
        assertEquals("준비중", orders.getOrders().get(0).status());
        assertEquals(200, call("logout","").statusCode());
        assertEquals(401, call("orders",null).statusCode());
    }
    @Test void I03_expiry() throws Exception {
        class TestClock extends Clock {
            Instant now = Instant.EPOCH;
            public Instant instant() { return now; }
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId z) { return Clock.fixed(now, z); }
        }
        var clock = new TestClock();
        start(clock);
        assertEquals(200, call("login",login).statusCode());
        clock.now = clock.now.plusSeconds(1799);
        assertEquals(200, call("orders",null).statusCode());
        clock.now = clock.now.plusSeconds(1);
        assertEquals(401, call("status",change).statusCode());
    }
    @Test void I04_malformed() throws Exception {
        start(Clock.systemUTC());
        call("login", login);
        assertEquals(400, call("status","id=abc").statusCode());
        var req = HttpRequest.newBuilder(URI.create(server.url()+"/api/status"))
                .POST(HttpRequest.BodyPublishers.ofString(change)).build();
        assertEquals(403, client.send(req,HttpResponse.BodyHandlers.ofString()).statusCode());
    }
}
