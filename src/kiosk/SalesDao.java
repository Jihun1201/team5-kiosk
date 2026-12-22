package kiosk;

import java.sql.*;
import java.time.*;
import java.util.*;

/**
 * 매장 로컬 시각과 결제 당시의 품목 단가로 매출을 집계한다.
 *
 * @param db 연결을 제공하는 데이터베이스
 */
public record SalesDao(Database db) {
    /**
     * 이름이 바뀐 동일 메뉴는 한 행으로 합치고 기간 내 마지막 판매명을 사용한다.
     *
     * @param period 집계 단위(day 또는 month)
     * @param date 조회할 날짜 또는 연월
     * @return 주문 건수, 잔 수, 매출, 메뉴별 판매를 담은 JSON
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     * @throws IllegalArgumentException 집계 단위나 날짜가 잘못된 경우
     */
    public String summary(String period,String date) throws SQLException {
        Json.require("day".equals(period) || "month".equals(period));
        boolean day=period.equals("day");
        LocalDate start;
        try { start=day?LocalDate.parse(date):YearMonth.parse(date).atDay(1); }
        catch (DateTimeException e) { throw new IllegalArgumentException(e); }
        Json.require(start.getYear()>=1 && start.getYear()<=9999);
        LocalDate end=day?start.plusDays(1):start.plusMonths(1);
        try (var c=db.open(); var ps=c.prepareStatement("""
                WITH paid AS (
                  SELECT o.order_id, i.menu_id, i.name, i.qty, i.unit_price,
                    ROW_NUMBER() OVER(PARTITION BY i.menu_id ORDER BY o.ordered_at DESC,o.order_id DESC,i.line_no) AS rn
                  FROM orders o JOIN order_items i ON o.order_id=i.order_id
                  WHERE o.ticket IS NOT NULL AND o.ordered_at>=? AND o.ordered_at<?
                )
                SELECT menu_id, MAX(CASE WHEN rn=1 THEN name END) AS label,
                       SUM(qty) AS cups, SUM(CAST(qty AS BIGINT)*unit_price) AS amount,
                       (SELECT COUNT(DISTINCT order_id) FROM paid) AS orders_count
                FROM paid GROUP BY menu_id ORDER BY cups DESC, amount DESC, menu_id
                """)) {
            ps.setObject(1,start.atStartOfDay()); ps.setObject(2,end.atStartOfDay());
            var rows=new StringJoiner(",","[","]");
            long count=0,total=0,cups=0;
            try (var rs=ps.executeQuery()) {
                while(rs.next()) {
                    count=rs.getLong("orders_count");
                    long qty=rs.getLong("cups"), amount=rs.getLong("amount");
                    total+=amount; cups+=qty;
                    rows.add("""
                        {"id":%d,"name":%s,"qty":%d,"amount":%d}
                        """.formatted(rs.getInt("menu_id"),Json.q(rs.getString("label")),qty,amount));
                }
            }
            return """
                {"count":%d,"cups":%d,"total":%d,"rows":%s}
                """.formatted(count,cups,total,rows);
        }
    }
}
