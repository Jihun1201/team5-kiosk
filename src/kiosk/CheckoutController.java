package kiosk;

import java.io.IOException;
import java.security.*;
import java.sql.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * 승인된 주문을 한 번만 저장하고 영수증 및 대기 현황을 제공한다.
 *
 * @param db 주문을 저장할 데이터베이스
 * @param cart 장바구니 검증 객체
 * @param payment 모의 결제 API
 */
public record CheckoutController(Database db, CartController cart, MockPaymentApi payment) {
    /**
     * HTTP 응답으로 바꿀 처리 결과.
     *
     * @param code HTTP 상태 코드
     * @param body 성공하면 주문 JSON, 실패하면 안내 문구
     */
    public record Result(int code,String body) {}

    /**
     * 같은 결제 키로 다른 내용이 들어왔는지 비교할 요청 해시를 만든다.
     *
     * @param input 요청 내용을 이은 문자열
     * @return 16진수로 표현한 SHA-256 값
     */
    private static String digest(String input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(UTF_8))); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /**
     * 단일 매장 서버에서 동시 재시도를 직렬화한다. ticket 고유 제약이 중복 저장도 방지한다.
     *
     * @param form 결제 키, 이용 방식, 결제 수단, 품목, 금액, 모의 응답 종류
     * @return 승인되면 200과 주문 정보, 거절은 402, 키 충돌은 409, 장애는 503
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     * @throws IllegalArgumentException 입력값이나 금액이 서버의 계산과 다른 경우
     */
    public synchronized Result checkout(Map<String,String> form) throws SQLException {
        String key=form.getOrDefault("key",""), type=form.getOrDefault("type","");
        String method=form.getOrDefault("method",""), items=form.getOrDefault("items","");
        String mode=form.getOrDefault("mode",""), amount=form.getOrDefault("amount","");
        Json.require(UUID.fromString(key).toString().equals(key) && Set.of("매장","포장").contains(type)
                && Set.of("card","pay").contains(method) && Set.of("ok","reject","error").contains(mode));
        String hash=digest(type+"|"+method+"|"+items+"|"+amount);
        try (var c=db.open()) {
            try (var ps=c.prepareStatement("SELECT request_hash FROM orders WHERE ticket=?")) {
                ps.setString(1,key);
                try (var rs=ps.executeQuery()) {
                    if(rs.next()) return hash.equals(rs.getString(1)) ? ticket(key)
                            : new Result(409,"이미 사용된 주문입니다. 이전 주문을 확인해 주세요.");
                }
            }
            var lines=cart.validate(items);
            int total=lines.stream().mapToInt(CartItemDto::totalPrice).sum();
            Json.require(total>0 && total==Integer.parseInt(amount));
            int response;
            try { response=payment.approve(method,total,mode); }
            catch(IOException ex) { response=503; }
            if(response==402) return new Result(402,"모의 결제가 거절됐습니다. 수단을 확인하고 다시 시도해 주세요.");
            if(response!=200) return new Result(503,"결제 테스트 API에 연결할 수 없습니다. 다시 시도해 주세요.");
            c.setAutoCommit(false);
            try {
                saveOrder(c,key,type,method,hash,lines,total);
                c.commit();
            } catch(SQLException e) { c.rollback(); throw e; }
        }
        return ticket(key);
    }

    /**
     * 주문 한 건과 품목 여러 행을 같은 연결로 저장한다. 확정과 취소는 호출한 쪽에서 한다.
     *
     * @param c 자동 커밋을 끈 연결
     * @param key 결제 키
     * @param type 매장 또는 포장
     * @param method 결제 수단
     * @param hash 요청 해시
     * @param lines 검증한 품목
     * @param total 결제 금액(원)
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
    private void saveOrder(Connection c,String key,String type,String method,String hash,
                           List<CartItemDto> lines,int total) throws SQLException {
        int id;
        try (var s=c.createStatement(); var rs=s.executeQuery("SELECT NEXT VALUE FOR order_number")) {
            rs.next(); id=rs.getInt(1);
        }
        String title=lines.get(0).menuName()+(lines.size()>1?" 외 "+(lines.size()-1)+"건":"");
        try (var ps=c.prepareStatement("""
              INSERT INTO orders(order_id,menu,quantity,dining_type,ordered_at,status,total,method,ticket,request_hash)
              VALUES(?,?,?,?,CURRENT_TIMESTAMP,'접수',?,?,?,?)""")) {
            ps.setInt(1,id); ps.setString(2,title);
            ps.setInt(3,lines.stream().mapToInt(CartItemDto::quantity).sum());
            ps.setString(4,type); ps.setInt(5,total); ps.setString(6,method);
            ps.setString(7,key); ps.setString(8,hash); ps.executeUpdate();
        }
        try (var ps=c.prepareStatement("INSERT INTO order_items(order_id,line_no,menu_id,name,options,qty,unit_price) VALUES(?,?,?,?,?,?,?)")) {
            int i=0;
            for (var item:lines) {
                ps.setInt(1,id); ps.setInt(2,++i); ps.setInt(3,item.menuId());
                ps.setString(4,item.menuName()); ps.setString(5,item.options());
                ps.setInt(6,item.quantity()); ps.setInt(7,item.unitPrice()); ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * 주문번호가 아닌 임의의 키로 해당 주문과 앞선 미완료 주문의 집계만 제공한다.
     *
     * @param key 결제할 때 사용한 키
     * @return 주문을 찾으면 200과 대기 현황, 없으면 404
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
    public Result ticket(String key) throws SQLException {
        try (var c=db.open(); var q=c.prepareStatement("SELECT * FROM orders WHERE ticket=?")) {
            q.setString(1,key);
            try (var rs=q.executeQuery()) {
                if(!rs.next()) return new Result(404,"주문을 찾을 수 없습니다.");
                int id=rs.getInt("order_id");
                try (var ps=c.prepareStatement("""
                        SELECT COUNT(*), COALESCE(SUM(quantity),0) FROM orders
                        WHERE status<>'완료' AND order_id<?""")) {
                    ps.setInt(1,id);
                    try (var before=ps.executeQuery()) {
                        before.next();
                        boolean done="완료".equals(rs.getString("status"));
                        return new Result(200,"""
                           {"id":%d,"status":%s,"ahead":%d,"cups":%d,"total":%d,"type":%s,"method":%s,"items":%s}
                           """.formatted(id,Json.q(rs.getString("status")),done?0:before.getInt(1),
                                done?0:before.getInt(2),rs.getInt("total"),Json.q(rs.getString("dining_type")),
                                Json.q(rs.getString("method")),OrderDao.itemsJson(c,id)));
                    }
                }
            }
        }
    }
}
