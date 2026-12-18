package kiosk;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** 실습 전용 독립 HTTP 결제 테스트 API. 카드번호나 결제 자격 증명을 받지 않는다. */
public final class MockPaymentApi implements AutoCloseable {
    private final HttpServer api;
    public MockPaymentApi() throws IOException {
        api=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        api.createContext("/approve",x -> {
            try (x) {
                String body=new String(x.getRequestBody().readNBytes(100),StandardCharsets.UTF_8);
                int status=!x.getRequestMethod().equals("POST") ||
                        !body.matches("(card|pay):[1-9][0-9]{0,7}:(ok|reject|error)") ? 400 :
                        body.endsWith(":ok") ? 200 : body.endsWith(":reject") ? 402 : 503;
                x.sendResponseHeaders(status,-1);
            }
        });
        api.start();
    }

    /** 승인, 거절, 장애를 실제 HTTP 응답으로 구분한다. */
    public int approve(String method,int amount,String scenario) throws IOException {
        var url=URI.create("http://127.0.0.1:"+api.getAddress().getPort()+"/approve").toURL();
        var conn=(HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
        conn.setConnectTimeout(1500);
        conn.setReadTimeout(2000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        try {
            try (var out=conn.getOutputStream()) {
                out.write((method+":"+amount+":"+scenario).getBytes(StandardCharsets.UTF_8));
            }
            return conn.getResponseCode();
        } finally { conn.disconnect(); }
    }
    @Override public void close() { api.stop(0); }
}
