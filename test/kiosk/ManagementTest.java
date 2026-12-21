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
        var f=new HashMap<>(Map.of("action","create","name","유자차","en","Yuzu Tea","price","4100","category","에이드",
                "keywords","달콤한, 상큼한,달콤한","hot","1","cookie","0","large","1","sold","0"));
        f.put("color","yellow");
        return f;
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
    /** 오늘 날짜로 만들어지는 초기 예시 주문을 다른 날로 옮겨 기간별 매출 검사와 섞이지 않게 한다. */
    private void samplesOn(String time) throws Exception {
        for(int id=101;id<=107;id++) date(id,time);
    }
    private void date(int id,String time) throws Exception {
        try(var c=db.open();var ps=c.prepareStatement("UPDATE orders SET ordered_at=? WHERE order_id=?")) {
            ps.setString(1,time);ps.setInt(2,id);assertEquals(1,ps.executeUpdate());
        }
    }

    @Test void M01_createAndRecommend() throws Exception {
        assertTrue(admin.change(tea()));
        var m=menus.findAllMenus().get(14);
        assertEquals(List.of("달콤한","상큼한"),m.keywords());
        var rec=new RecommendController(menus,new OrderDao(db));
        assertTrue(rec.recommend("mid",Set.of("달콤한","상큼한")).stream().anyMatch(d->d.menu().equals(m)));
        assertTrue(rec.recommend("low",Set.of("달콤한","상큼한")).stream().noneMatch(d->d.menu().equals(m)));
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
        assertTrue(new RecommendController(menus,new OrderDao(db)).recommend("all",Set.of("달콤한","상큼한")).stream().noneMatch(d->d.menu().menuId()==15));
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
    @Test void M10_fixedKeywords() throws Exception {
        var pack=LanguagePack.load();
        String html=java.nio.file.Files.readString(java.nio.file.Path.of("web/index.html"));
        for(String k:MenuAdminController.KEYWORDS) {
            assertTrue(pack.words().containsKey(k),k);
            assertTrue(html.contains("name=\"keyword\" value=\""+k+"\""),k);
        }
        for(var m:menus.findAllMenus())assertTrue(MenuAdminController.KEYWORDS.containsAll(m.keywords()),m.menuName());
        for(String bad:List.of("시원한","달콤한,시원한","달콤한,","")) {
            var f=tea();f.put("keywords",bad);
            assertThrows(IllegalArgumentException.class,()->admin.change(f),bad);
        }
        // 전에 직접 만든 키워드가 있는 메뉴도 품절 처리와 수정을 할 수 있다.
        assertTrue(admin.change(tea()));
        try(var c=db.open()){c.createStatement().execute("UPDATE menus SET keywords='시원한' WHERE menu_id=15");}
        var f=change(15,1,"update");f.put("keywords","시원한");f.put("sold","1");
        assertTrue(admin.change(f));
        assertTrue(admin.change(change(15,2,"update")));
        var g=change(15,3,"update");g.put("keywords","시원한");
        assertThrows(IllegalArgumentException.class,()->admin.change(g));
    }
    @Test void M11_fixedCategories() throws Exception {
        var pack=LanguagePack.load();
        String html=java.nio.file.Files.readString(java.nio.file.Path.of("web/index.html"));
        for(String c:MenuAdminController.CATEGORIES) {
            assertTrue(pack.words().containsKey(c),c);
            assertTrue(html.contains("<option>"+c+"</option>"),c);
        }
        for(var m:menus.findAllMenus())assertTrue(MenuAdminController.CATEGORIES.contains(m.category()),m.menuName());
        for(String bad:List.of("디저트","전체","커피류","")) {
            var f=tea();f.put("category",bad);
            assertThrows(IllegalArgumentException.class,()->admin.change(f),bad);
        }
        // 전에 직접 만든 카테고리의 메뉴도 품절 처리와 수정을 할 수 있다.
        assertTrue(admin.change(tea()));
        try(var c=db.open()){c.createStatement().execute("UPDATE menus SET category='디저트' WHERE menu_id=15");}
        var f=change(15,1,"update");f.put("category","디저트");f.put("sold","1");
        assertTrue(admin.change(f));
        assertTrue(admin.change(change(15,2,"update")));
        var g=change(15,3,"update");g.put("category","디저트");
        assertThrows(IllegalArgumentException.class,()->admin.change(g));
    }
    @Test void M12_drinkColors() throws Exception {
        String html=java.nio.file.Files.readString(java.nio.file.Path.of("web/index.html"));
        String shop=java.nio.file.Files.readString(java.nio.file.Path.of("web/shop.js"));
        for(String c:MenuAdminController.COLORS) {
            var hex=java.util.regex.Pattern.compile("\\b"+c+": '([0-9a-f]{6})'").matcher(shop);
            assertTrue(hex.find(),c);
            assertTrue(html.contains("value=\""+c+"\"><svg viewBox=\"0 0 30 30\" aria-hidden=\"true\"><circle cx=\"15\" cy=\"15\" r=\"14\" fill=\"#"+hex.group(1)+"\""),c);
        }
        assertTrue(menus.findAllMenus().stream().allMatch(m->m.color().isEmpty()));
        for(String bad:List.of("","black","#ff0000")) {
            var f=tea();f.put("color",bad);
            assertThrows(IllegalArgumentException.class,()->admin.change(f),bad);
        }
        assertTrue(admin.change(tea()));
        assertTrue(menus.findAllMenus().get(14).json().contains("\"color\":\"yellow\""));
        var f=change(15,1,"update");f.put("color","");
        assertThrows(IllegalArgumentException.class,()->admin.change(f));
        // 색을 고르지 않은 기본 메뉴는 그림을 유지하거나 새 색으로 바꿀 수 있다.
        var g=change(2,1,"update");g.put("name","카페 라떼");g.put("color","");
        assertTrue(admin.change(g));
        g.put("rev","2");g.put("color","mint");
        assertTrue(admin.change(g));
        assertEquals("mint",menus.findAllMenus().get(1).color());
    }
    @Test void S01_noSales() throws Exception {
        samplesOn("2026-10-01 12:00:00");
        assertEquals(402,pay("1,1,ice,R,0",3200,"reject"));
        assertEquals(503,pay("1,1,ice,R,0",3200,"error"));
        assertEquals("{\"count\":0,\"cups\":0,\"total\":0,\"rows\":[]}",sales.summary("day",LocalDate.now().toString()).strip());
    }
    @Test void S02_approvedOrderAndOptions() throws Exception {
        samplesOn("2026-10-01 12:00:00");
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
        samplesOn("2026-10-01 12:00:00");
        for(int i=0;i<3;i++)assertEquals(200,pay("1,1,ice,R,0",3200,"ok"));
        date(108,"2026-12-01 00:00:00");date(109,"2026-12-31 23:59:59.999");date(110,"2027-01-01 00:00:00");
        assertTrue(sales.summary("month","2026-12").contains("\"total\":6400"));
        assertTrue(sales.summary("day","2026-12-31").contains("\"total\":3200"));
        assertTrue(sales.summary("month","2027-01").contains("\"total\":3200"));
    }
    @Test void S04_historicalPriceAndDeletion() throws Exception {
        samplesOn("2026-10-01 12:00:00");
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
    @Test void S06_samplePayments() throws Exception {
        samplesOn("2026-10-01 12:00:00");
        var report=sales.summary("day","2026-10-01");
        assertTrue(report.contains("\"count\":7,\"cups\":11,\"total\":43300"),report);
        assertTrue(report.contains("\"name\":\"아메리카노\",\"qty\":5,\"amount\":16000"),report);
        db.initialize();
        assertEquals(report,sales.summary("day","2026-10-01"));
        try(var c=db.open();var rs=c.createStatement().executeQuery(
                "SELECT COUNT(*),SUM(total) FROM orders WHERE order_id BETWEEN 101 AND 107 AND ticket IS NOT NULL AND method IS NOT NULL")) {
            rs.next();assertEquals(7,rs.getInt(1));assertEquals(43300,rs.getInt(2));
        }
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
