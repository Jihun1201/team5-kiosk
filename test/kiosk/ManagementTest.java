package kiosk;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;

/** 메뉴 변경 전후의 손님 주문 및 영업일 경계를 검증한다. */
class ManagementTest {
    private final Database db=new Database("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
    private final MenuDao menus=new MenuDao(db);
    private final MenuAdminController admin=new MenuAdminController(menus);
    private final SalesDao sales=new SalesDao(db);
    private final CartController cart=new CartController(menus);
    private MockPaymentApi mock;
    private CheckoutController checkout;

    @BeforeEach void init() throws Exception {
        db.initialize();
        mock=new MockPaymentApi();
        checkout=new CheckoutController(db,cart,mock);
    }
    @AfterEach void close() throws Exception {
        mock.close();
        try(var c=db.open()){c.createStatement().execute("SHUTDOWN");}
    }
    private Map<String,String> tea() {
        return new HashMap<>(Map.of("action","create","name","유자차","en","Yuzu Tea","price","4100","category","차",
                "keywords","유자, 상큼한,유자","hot","1","cookie","0","large","1","sold","0"));
    }
    private Map<String,String> change(int id,int rev,String action) {
        var f=tea();f.put("action",action);f.put("id",""+id);f.put("rev",""+rev);return f;
    }
    private int pay(String items,int total,String mode) throws Exception {
        return checkout.checkout(Map.of("items",items,"amount",""+total,"type","매장","mode",mode,
                "key",UUID.randomUUID().toString(),"method","card")).code();
    }
    private void finish(int id) throws Exception {
        var orders=new OrderController(new OrderDao(db));
        orders.changeStatus(id,"접수","준비중","owner");
        assertTrue(orders.changeStatus(id,"준비중","완료","owner"));
    }
    private void date(int id,String time) throws Exception {
        try(var c=db.open();var ps=c.prepareStatement("UPDATE orders SET ordered_at=? WHERE order_id=?")) {
            ps.setString(1,time);ps.setInt(2,id);assertEquals(1,ps.executeUpdate());
        }
    }

    @Test void M01_createAndRecommend() throws Exception {
        assertTrue(admin.change(tea()));
        var m=menus.findAllMenus().get(14);
        assertEquals(List.of("유자","상큼한"),m.keywords());
        var rec=new RecommendController(menus,new OrderDao(db));
        assertEquals(m,rec.recommend("mid",Set.of("유자")).get(0).menu());
        assertTrue(rec.recommend("low",Set.of("유자")).isEmpty());
    }
    @Test void M02_invalidFields() throws Exception {
        for(String key:tea().keySet()) {
            var f=tea();f.put(key," ");
            assertThrows(IllegalArgumentException.class,()->admin.change(f),key);
        }
        for(String v:List.of("0","-1","100000","1.5")) {
            var f=tea();f.put("price",v);
            assertThrows(IllegalArgumentException.class,()->admin.change(f));
        }
        assertEquals(14,menus.findAllMenus().size());
    }
    @Test void M03_duplicateAndStale() throws Exception {
        assertTrue(admin.change(tea()));
        assertFalse(admin.change(tea()));
        assertTrue(admin.change(change(15,1,"update")));
        assertFalse(admin.change(change(15,1,"update")));
        assertFalse(admin.change(change(15,1,"delete")));
    }
    @Test void M04_optionAndPrice() throws Exception {
        admin.change(tea());
        assertThrows(IllegalArgumentException.class,()->cart.validate("15,1,hot,L,1"));
        var f=change(15,1,"update");f.put("price","4300");f.put("hot","0");f.put("large","0");
        assertTrue(admin.change(f));
        assertThrows(IllegalArgumentException.class,()->cart.validate("15,1,hot,R,0"));
        assertThrows(IllegalArgumentException.class,()->cart.validate("15,1,ice,L,0"));
        assertThrows(IllegalArgumentException.class,()->pay("15,1,ice,R,0",4100,"ok"));
        assertThrows(IllegalArgumentException.class,()->pay("15,1,ice,R,0,1",4300,"ok"));
        assertEquals(4300,cart.validate("15,1,ice,R,0,2").get(0).unitPrice());
        assertEquals(200,pay("15,1,ice,R,0",4300,"ok"));
    }
    @Test void M05_soldOutAndResume() throws Exception {
        admin.change(tea());
        var f=change(15,1,"update");f.put("sold","1");admin.change(f);
        assertThrows(IllegalArgumentException.class,()->cart.validate("15,1,ice,R,0"));
        assertTrue(new RecommendController(menus,new OrderDao(db)).recommend("all",Set.of("유자")).isEmpty());
        assertTrue(admin.change(change(15,2,"update")));
        assertEquals(4100,cart.validate("15,1,ice,R,0").get(0).unitPrice());
    }
    @Test void M06_deleteAndRestart() throws Exception {
        finish(106);
        assertTrue(admin.change(change(1,1,"delete")));
        db.initialize();
        assertEquals(13,menus.findAllMenus().size());
        assertThrows(IllegalArgumentException.class,()->cart.validate("1,1,ice,R,0"));
        var f=tea();f.put("name","아메리카노");assertTrue(admin.change(f));
        assertFalse(new OrderDao(db).findSalesByMenuIds(List.of(15)).containsKey(15));
    }
    @Test void M07_deleteBlockedByActiveOrder() throws Exception {
        var orders=new OrderController(new OrderDao(db));
        assertEquals(200,pay("10,1,ice,R,0;11,1,ice,R,0",8700,"ok"));
        for(int id:List.of(10,11))assertFalse(admin.change(change(id,1,"delete")),"접수");
        assertTrue(orders.changeStatus(108,"접수","준비중","owner"));
        for(int id:List.of(10,11))assertFalse(admin.change(change(id,1,"delete")),"준비중");
        assertEquals(14,menus.findAllMenus().size());
        assertTrue(orders.changeStatus(108,"준비중","완료","owner"));
        for(int id:List.of(10,11))assertTrue(admin.change(change(id,1,"delete")),"완료");
        // 초기 시연 주문: 103 말차 라떼는 준비중, 102 바닐라 라떼는 완료 상태이다.
        assertFalse(admin.change(change(6,1,"delete")));
        finish(103);
        assertTrue(admin.change(change(6,1,"delete")));
        assertTrue(admin.change(change(3,1,"delete")));
        assertTrue(admin.change(change(4,1,"delete")),"주문이 없는 메뉴");
    }
    @Test void M08_englishName() throws Exception {
        assertTrue(menus.findAllMenus().stream().noneMatch(m->m.englishName().isEmpty()));
        assertTrue(admin.change(tea()));
        assertEquals("Yuzu Tea",menus.findAllMenus().get(14).englishName());
        var f=change(15,1,"update");f.put("en"," Honey \"Yuzu\" Tea ");
        assertTrue(admin.change(f));
        var m=menus.findAllMenus().get(14);
        assertEquals("Honey \"Yuzu\" Tea",m.englishName());
        assertEquals("유자차",m.menuName());
        assertTrue(m.json().contains("\"en\":\"Honey \\\"Yuzu\\\" Tea\""),m.json());
        for(String bad:List.of(""," ","유자 Tea","a".repeat(61),"Yuzu\nTea")) {
            var g=change(15,2,"update");g.put("en",bad);
            assertThrows(IllegalArgumentException.class,()->admin.change(g),bad);
        }
    }
    @Test void M09_menusWithoutEnglishName() throws Exception {
        assertTrue(admin.change(tea()));
        // 영어 이름 열이 없던 기존 DB를 다시 여는 상황이다.
        try(var c=db.open()){c.createStatement().execute("ALTER TABLE menus DROP COLUMN name_en");}
        db.initialize();
        var all=menus.findAllMenus();
        assertEquals(15,all.size());
        assertEquals("Americano",all.get(0).englishName());
        assertEquals("",all.get(14).englishName());
        var f=change(15,1,"update");f.put("en","");f.put("sold","1");
        assertTrue(admin.change(f));
        assertTrue(menus.findAllMenus().get(14).isSoldOut());
        assertTrue(admin.change(change(15,2,"update")));
        assertEquals("Yuzu Tea",menus.findAllMenus().get(14).englishName());
        // 점주가 바꾼 영어 이름은 재시작해도 유지한다.
        f=change(1,1,"update");f.put("name","아메리카노");f.put("en","Black Coffee");
        assertTrue(admin.change(f));
        db.initialize();
        assertEquals("Black Coffee",menus.findAllMenus().get(0).englishName());
    }
    @Test void S01_noSales() throws Exception {
        assertEquals(402,pay("1,1,ice,R,0",3200,"reject"));
        assertEquals(503,pay("1,1,ice,R,0",3200,"error"));
        assertEquals("{\"count\":0,\"cups\":0,\"total\":0,\"rows\":[]}",sales.summary("day",LocalDate.now().toString()).strip());
    }
    @Test void S02_approvedOrderAndOptions() throws Exception {
        assertEquals(200,pay("1,1,ice,R,0;2,2,hot,L,1",15600,"ok"));
        date(108,"2026-12-31 23:59:59");
        var report=sales.summary("day","2026-12-31");
        assertTrue(report.contains("\"count\":1,\"cups\":3,\"total\":15600"),report);
        assertTrue(report.contains("\"name\":\"카페 라떼\",\"qty\":2,\"amount\":12400"));
        assertTrue(report.indexOf("카페 라떼")<report.indexOf("아메리카노"));
        new OrderController(new OrderDao(db)).changeStatus(108,"접수","준비중","owner");
        assertEquals(report,sales.summary("day","2026-12-31"));
    }
    @Test void S03_periodBoundary() throws Exception {
        for(int i=0;i<3;i++)assertEquals(200,pay("1,1,ice,R,0",3200,"ok"));
        date(108,"2026-12-01 00:00:00");date(109,"2026-12-31 23:59:59.999");date(110,"2027-01-01 00:00:00");
        assertTrue(sales.summary("month","2026-12").contains("\"total\":6400"));
        assertTrue(sales.summary("day","2026-12-31").contains("\"total\":3200"));
        assertTrue(sales.summary("month","2027-01").contains("\"total\":3200"));
    }
    @Test void S04_historicalPriceAndDeletion() throws Exception {
        admin.change(tea());
        assertEquals(200,pay("15,1,ice,R,0",4100,"ok"));date(108,"2026-11-01 10:00:00");
        var f=change(15,1,"update");f.put("name","생유자차");f.put("price","4300");admin.change(f);
        assertEquals(200,pay("15,1,ice,R,0",4300,"ok"));date(109,"2026-11-02 11:00:00");
        assertFalse(admin.change(change(15,2,"delete")));
        finish(108);finish(109);
        assertTrue(admin.change(change(15,2,"delete")));
        assertTrue(sales.summary("day","2026-11-01").contains("\"name\":\"유자차\""));
        assertTrue(sales.summary("month","2026-11").contains("\"name\":\"생유자차\",\"qty\":2,\"amount\":8400"));
    }
    @Test void S05_invalidDates() {
        assertThrows(IllegalArgumentException.class,()->sales.summary("week","2026-12"));
        assertThrows(IllegalArgumentException.class,()->sales.summary("month","2026-13"));
        assertThrows(IllegalArgumentException.class,()->sales.summary("day","2026-02-29"));
    }
    @Test void H01_authentication() throws Exception {
        try(var server=new Server(db,0,Clock.systemUTC())) {
            var client=HttpClient.newHttpClient();
            for(String path:List.of("sales","manage-menu")) {
                var req=HttpRequest.newBuilder(URI.create(server.url()+"/api/"+path))
                    .header("X-Kiosk","1").POST(HttpRequest.BodyPublishers.ofString("action=delete&id=1&rev=1")).build();
                assertEquals(401,client.send(req,HttpResponse.BodyHandlers.ofString()).statusCode());
            }
            assertEquals(14,menus.findAllMenus().size());
        }
    }
}
