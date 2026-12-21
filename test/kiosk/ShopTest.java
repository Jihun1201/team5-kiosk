package kiosk;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import java.net.*;
import java.net.http.*;
import java.sql.SQLException;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;

/** 손님과 점주가 동일한 주문을 보는지 독립된 메모리 DB로 검증한다. */
class ShopTest {
    private final Database db=new Database("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
    private final MenuDao menus=new MenuDao(db);
    private final OrderDao orders=new OrderDao(db);
    private final RecommendController recommend=new RecommendController(menus,orders);
    private final CartController cart=new CartController(menus);
    private final String key=UUID.randomUUID().toString();
    private final String items="1,1,ice,R,0;2,2,hot,L,1";
    private MockPaymentApi payment;
    private CheckoutController checkout;

    @BeforeEach void setup() throws Exception {
        db.initialize();
        payment=new MockPaymentApi();
        checkout=new CheckoutController(db,cart,payment);
    }

    @AfterEach void close() throws Exception {
        payment.close();
        try (var c=db.open()) { c.createStatement().execute("SHUTDOWN"); }
    }

    private Map<String,String> form(String mode) {
        return new HashMap<>(Map.of("key",key,"type","포장","method","pay",
                "mode",mode,"items",items,"amount","15600"));
    }

    @Test void R01_catalogAndPrice() throws Exception {
        assertEquals(14,menus.findAllMenus().size());
        assertTrue(RecommendController.filterByPrice(3999,"low"));
        assertFalse(RecommendController.filterByPrice(4000,"low"));
        assertTrue(RecommendController.filterByPrice(4000,"mid"));
        assertTrue(RecommendController.filterByPrice(4999,"mid"));
        assertFalse(RecommendController.filterByPrice(5000,"mid"));
        assertTrue(RecommendController.filterByPrice(5000,"high"));
    }

    @Test void R02_fourFullSuppressPartial() throws Exception {
        var choices=recommend.recommend("all",Set.of("부드러운","카페인"));
        assertEquals(List.of(2,3,6,7),choices.stream().map(x->x.menu().menuId()).toList());
        var sweet=recommend.recommend("all",Set.of("달콤한"));
        assertEquals(7,sweet.size());
        assertTrue(sweet.stream().noneMatch(x->x.menu().isSoldOut()));
    }

    @Test void R03_partialAndFull() throws Exception {
        var choices=recommend.recommend("mid",Set.of("부드러운","고소한"));
        assertEquals(List.of(2,3,6,5,7),choices.stream().map(x->x.menu().menuId()).toList());
        assertEquals(2,choices.get(0).matchedKeywords().size());
    }

    @Test void R04_thirdPlaceTie() throws Exception {
        var m=menus.findAllMenus().get(0);
        var one=List.of("깔끔한");
        var best=new RecommendDto(m,List.of("깔끔한","카페인"),0);
        var second=new RecommendDto(m,one,10);
        var tie=new RecommendDto(m,one,4);
        assertEquals(List.of(best,second,tie,tie),RecommendController.selectTopRanked(
                List.of(tie,new RecommendDto(m,one,3),second,best,tie)));
    }

    @Test void R05_emptyOrInvalid() throws Exception {
        assertTrue(recommend.recommend("low",Set.of("고소한")).isEmpty());
        assertThrows(IllegalArgumentException.class,()->recommend.recommend("low",Set.of()));
        assertThrows(IllegalArgumentException.class,()->recommend.recommend("all",Set.of("미등록")));
        assertThrows(IllegalArgumentException.class,()->recommend.recommend("unknown",Set.of("깔끔한")));
    }

    @Test void R06_salesAfterPayment() throws Exception {
        var ids=List.of(1,2);
        assertEquals(Map.of(1,5,2,2),orders.findSalesByMenuIds(ids));
        checkout.checkout(form("ok"));
        assertEquals(Map.of(1,6,2,4),orders.findSalesByMenuIds(ids));
    }

    @Test void C01_options() throws Exception {
        var lines=cart.validate(items);
        assertEquals(3200,lines.get(0).totalPrice());
        assertEquals(12400,lines.get(1).totalPrice());
        assertEquals("핫 · 라지 · 쿠키 세트",lines.get(1).options());
        assertEquals(20,cart.validate("1,20,ice,R,0").get(0).quantity());
    }

    @Test void C02_invalidLines() {
        for(String bad:List.of("","1,1","14,1,ice,R,0","99,1,ice,R,0","1,0,ice,R,0",
                "1,21,ice,R,0","9,1,hot,R,0","2,1,ice,X,0","2,1,ice,R,2",items+";1,2,ice,R,0",
                "1,1,ice,R,0;".repeat(31))) {
            assertThrows(IllegalArgumentException.class,()->cart.validate(bad),bad);
        }
    }

    @Test void C03_invalidCheckout() throws Exception {
        for (String field:List.of("amount","key","type","method","mode")) {
            var f=form("ok"); f.put(field,"1");
            assertThrows(IllegalArgumentException.class,()->checkout.checkout(f));
        }
        assertEquals(7,orders.findAll().size());
    }

    @Test void P01_retry() throws Exception {
        assertEquals(402,checkout.checkout(form("reject")).code());
        assertEquals(503,checkout.checkout(form("error")).code());
        assertEquals(404,checkout.ticket(key).code());
        assertEquals(7,orders.findAll().size());
        var paid=checkout.checkout(form("ok"));
        assertEquals(200,paid.code());
        assertTrue(paid.body().contains("\"id\":108"));
        var order=orders.findAll().get(0);
        assertEquals(15600,order.total());
        assertEquals(3,order.quantity());
        assertTrue(order.itemsJson().contains("쿠키 세트"));
        assertEquals("접수",order.status());
    }

    @Test void P02_duplicateConcurrent() throws Exception {
        var pool=Executors.newFixedThreadPool(2);
        try {
            Callable<CheckoutController.Result> pay=()->checkout.checkout(form("ok"));
            var both=pool.invokeAll(List.of(pay,pay));
            assertEquals(200,both.get(0).get().code());
            assertEquals(both.get(0).get(),both.get(1).get());
            assertEquals(8,orders.findAll().size());
            var changed=form("ok"); changed.put("type","매장");
            assertEquals(409,checkout.checkout(changed).code());
        } finally { pool.shutdownNow(); }
    }

    @Test void P03_rollback() throws Exception {
        try (var c=db.open()) {
            c.createStatement().execute("ALTER TABLE order_items ADD CHECK(line_no=1)");
            assertThrows(SQLException.class,()->checkout.checkout(form("ok")));
            assertEquals(7,orders.findAll().size());
            try (var lines=c.createStatement().executeQuery("SELECT COUNT(*) FROM order_items")) {
                // 실패한 결제의 품목은 남지 않고 초기 예시 주문 7건의 품목만 있다.
                lines.next(); assertEquals(7,lines.getInt(1));
            }
        }
    }

    @Test void T01_queueAndAdmin() throws Exception {
        var receipt=checkout.checkout(form("ok")).body();
        assertTrue(receipt.contains("\"ahead\":5,\"cups\":8"));
        assertEquals(404,checkout.ticket(UUID.randomUUID().toString()).code());
        var admin=new OrderController(orders);
        assertTrue(admin.changeStatus(104,"준비중","완료","owner"));
        assertTrue(checkout.ticket(key).body().contains("\"ahead\":4,\"cups\":6"));
        assertTrue(admin.changeStatus(108,"접수","준비중","owner"));
        assertTrue(checkout.ticket(key).body().contains("\"status\":\"준비중\""));
        assertTrue(admin.changeStatus(108,"준비중","완료","owner"));
        assertTrue(checkout.ticket(key).body().contains("\"status\":\"완료\",\"ahead\":0,\"cups\":0"));
    }

    @Test void T02_multipleOrders() throws Exception {
        checkout.checkout(form("ok"));
        var f=form("ok"); f.put("key",UUID.randomUUID().toString()); f.put("method","card"); f.put("type","매장");
        var second=checkout.checkout(f);
        assertTrue(second.body().contains("\"id\":109"));
        assertTrue(second.body().contains("\"ahead\":6,\"cups\":11"));
        db.initialize();
        assertEquals(9,orders.findAll().size());
        assertEquals(second,checkout.ticket(f.get("key")));
    }

    @Test void T03_httpSeparation() throws Exception {
        try (var server=new Server(db,0,Clock.systemUTC())) {
            var client=HttpClient.newHttpClient();
            var string=HttpResponse.BodyHandlers.ofString();
            String api=server.url()+"/api/";
            var pay=HttpRequest.newBuilder(URI.create(api+"checkout")).header("X-Kiosk","1")
                .POST(HttpRequest.BodyPublishers.ofString("key="+key+"&items="+items+
                        "&type=포장&amount=15600&method=pay&mode=ok")).build();
            assertEquals(200,client.send(pay,string).statusCode());
            var list=HttpRequest.newBuilder(URI.create(api+"orders")).GET().build();
            assertEquals(401,client.send(list,string).statusCode());
            var login=HttpRequest.newBuilder(URI.create(api+"login")).header("X-Kiosk","1")
                    .POST(HttpRequest.BodyPublishers.ofString("id=owner&pw=Cafe5!2026")).build();
            var cookie=client.send(login,string).headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
            var admin=HttpRequest.newBuilder(list.uri()).header("Cookie",cookie).GET().build();
            var result=client.send(admin,string).body();
            assertTrue(result.contains("쿠키 세트"));
            assertFalse(result.contains(key));
        }
    }
}
