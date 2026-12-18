package kiosk;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Clock;
import java.util.*;
import java.util.regex.Pattern;

/** SYS01-001의 언어 자료와 HTTP 계약. 화면과 실제 발화 이벤트는 Chrome에서 별도로 확인한다. */
class AccessTest {
    private final Database db=new Database("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
    private LanguagePack pack;
    @BeforeEach void setup() throws Exception {
        db.initialize();
        pack=LanguagePack.load();
    }
    @AfterEach void cleanup() throws Exception {
        try(var c=db.open()){c.createStatement().execute("SHUTDOWN");}
    }

    @Test void L01_languagesAndVoiceTags() {
        var ko=pack.select("ko");
        assertEquals("ko-KR",ko.speech());
        assertEquals("en-US",pack.select("en").speech());
        assertEquals("음성 안내",ko.text("음성 안내"));
        assertEquals("Voice guide",pack.text("음성 안내"));
        assertEquals("Easy mode",pack.text("쉬운 모드"));
        assertThrows(IllegalArgumentException.class,()->pack.select("xx"));
    }

    @Test void L02_catalogCoverage() throws Exception {
        for(var m:new MenuDao(db).findAllMenus()) {
            assertNotEquals(m.menuName(),pack.text(m.menuName()));
            assertNotEquals(m.category(),pack.text(m.category()));
            for(String key:m.keywords())assertNotEquals(key,pack.text(key));
        }
        assertEquals("Caffè Latte",pack.text("카페 라떼"));
        assertEquals("Caffeine-free",pack.text("카페인 없음"));
    }

    @Test void L03_labelsAndOptions() throws Exception {
        String html=Files.readString(Path.of("web/shop.html"));
        var labels=Pattern.compile(">([^<>]*[가-힣][^<>]*)<|aria-label=\"([^\"]+)\"").matcher(html);
        while(labels.find()) {
            String text=(labels.group(1)==null?labels.group(2):labels.group(1)).strip();
            if(!text.equals("한국어"))assertTrue(pack.words().containsKey(text),text);
        }
        var line=new CartController(new MenuDao(db)).validate("2,2,hot,L,1,1").get(0);
        assertEquals(List.of("Hot","Large","Cookie combo"),
                Arrays.stream(line.options().split(" · ")).map(pack::text).toList());
        assertEquals(12400,line.totalPrice());
    }

    @Test void L04_placeholders() {
        var token=Pattern.compile("\\{\\d+}");
        for(var pair:pack.words().entrySet()) {
            var source=token.matcher(pair.getKey()).results().map(m->m.group()).sorted().toList();
            var translated=token.matcher(pair.getValue()).results().map(m->m.group()).sorted().toList();
            assertEquals(source,translated,pair.getKey());
        }
        assertTrue(pack.text("앞선 주문 {0}건 · 대기 음료 {1}잔").contains("{1}"));
    }

    @Test void L05_customMenuFallback() {
        String custom="오늘의 신메뉴 \"봄\"";
        assertEquals(custom,pack.text(custom));
        assertEquals(custom,pack.select("ko").text(custom));
        assertThrows(UnsupportedOperationException.class,()->pack.words().put(custom,"Special"));
    }

    @Test void L06_publicLanguageApi() throws Exception {
        try(var server=new Server(db,0,Clock.systemUTC())) {
            var client=HttpClient.newHttpClient();
            for(String code:List.of("ko","en","xx")) {
                var request=HttpRequest.newBuilder(URI.create(server.url()+"/api/language/"+code)).GET().build();
                var r=client.send(request,HttpResponse.BodyHandlers.ofString());
                assertEquals(code.equals("xx")?400:200,r.statusCode());
                if(r.statusCode()==200) {
                    assertEquals(pack.select(code).json(),r.body());
                    assertTrue(r.headers().firstValue("Content-Type").orElseThrow().startsWith("application/json"));
                }
                assertTrue(r.headers().firstValue("Set-Cookie").isEmpty());
            }
            var orders=HttpRequest.newBuilder(URI.create(server.url()+"/api/orders")).GET().build();
            assertEquals(401,client.send(orders,HttpResponse.BodyHandlers.ofString()).statusCode());
        }
    }

    @Test void L07_assetDelivery() throws Exception {
        try(var server=new Server(db,0,Clock.systemUTC())) {
            var client=HttpClient.newHttpClient();
            for(String file:List.of("access.css","access.js","shop.js","shop.html")) {
                var request=HttpRequest.newBuilder(URI.create(server.url()+(file.equals("shop.html")?"/":"/"+file))).GET().build();
                var r=client.send(request,HttpResponse.BodyHandlers.ofString());
                assertEquals(200,r.statusCode());
                assertEquals(Files.readString(Path.of("web",file)),r.body());
            }
        }
    }
}
