package kiosk;

import java.util.*;
import java.sql.*;
import java.time.LocalDateTime;

/** 주문 데이터 접근. 화면에서 읽었던 상태를 갱신 조건으로 사용한다. */
public record OrderDao(Database db) {
    /** 품목 상세가 없는 초기 시연 주문 101~107번의 메뉴 번호이다. */
    static final String SAMPLE_ITEMS =
            "(VALUES (101,1),(102,3),(103,6),(104,2),(105,9),(106,1),(107,12)) m(order_id,menu_id)";

    /** 기존 시연 주문과 새 결제 상세의 음료별 판매 잔 수를 중복 없이 합산한다. */
    public Map<Integer,Integer> findSalesByMenuIds(List<Integer> ids) throws SQLException {
        var result = new HashMap<Integer,Integer>();
        try (var c=db.open(); var s=c.createStatement(); var rs=s.executeQuery("""
                SELECT menu_id, SUM(qty) FROM (
                  SELECT menu_id, qty FROM order_items
                  UNION ALL
                  SELECT m.menu_id, o.quantity FROM orders o JOIN
                """+SAMPLE_ITEMS+"""
                   ON m.order_id=o.order_id WHERE o.ticket IS NULL
                ) totals GROUP BY menu_id""")) {
            while(rs.next()) if(ids.contains(rs.getInt(1))) result.put(rs.getInt(1),rs.getInt(2));
        }
        return result;
    }

    /** 결제 시점의 품목과 옵션을 읽는다. */
    static String itemsJson(Connection c,int id) throws SQLException {
        var values=new StringJoiner(",", "[", "]");
        try (var ps=c.prepareStatement("SELECT * FROM order_items WHERE order_id=? ORDER BY line_no")) {
            ps.setInt(1,id);
            try (var rs=ps.executeQuery()) {
                while(rs.next()) values.add(new CartItemDto(rs.getInt("menu_id"),rs.getString("name"),
                        rs.getString("options"),rs.getInt("qty"),rs.getInt("unit_price")).json());
            }
        }
        return values.toString();
    }

    /** 최근 접수 순서로 모든 주문을 반환한다. */
    public List<OrderDto> findAll() throws SQLException {
        var result = new ArrayList<OrderDto>();
        try (var conn = db.open(); var st = conn.createStatement();
             var rs = st.executeQuery("SELECT * FROM orders ORDER BY ordered_at DESC, order_id DESC")) {
            while (rs.next()) {
                result.add(new OrderDto(rs.getInt("order_id"), rs.getString("menu"),
                        rs.getInt("quantity"), rs.getString("dining_type"),
                        rs.getObject("ordered_at", LocalDateTime.class),
                        rs.getString("status"), rs.getString("updated_by"),
                        rs.getInt("total"),rs.getString("method"),itemsJson(conn,rs.getInt("order_id"))));
            }
        }
        return List.copyOf(result);
    }

    /** 조건부 UPDATE로 중복 요청을 거부한다. 상태와 변경자는 함께 저장한다. */
    boolean updateStatus(int id, String expected, String next, String actor) throws SQLException {
        try (var conn = db.open(); var ps = conn.prepareStatement(
                "UPDATE orders SET status=?, updated_by=? WHERE order_id=? AND status=?")) {
            ps.setString(1, next);
            ps.setString(2, actor);
            ps.setInt(3, id);
            ps.setString(4, expected);
            return ps.executeUpdate() == 1;
        }
    }
}
