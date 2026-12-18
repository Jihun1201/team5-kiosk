package kiosk;

import java.sql.SQLException;
import java.util.List;

/** SYS02-003 중 주문 내역 조회와 상태 전이 규칙을 담당한다. */
public record OrderController(OrderDao dao) {
    /** 최신 주문부터 조회한다. */
    public List<OrderDto> getOrders() throws SQLException {
        return dao.findAll();
    }

    /** 접수 → 준비중 → 완료만 허용한다. 이미 바뀌었거나 없는 주문은 false이다. */
    public boolean changeStatus(int id, String expected, String next, String actor) throws SQLException {
        boolean legal = ("접수".equals(expected) && "준비중".equals(next))
                     || ("준비중".equals(expected) && "완료".equals(next));
        return legal && id > 0 && actor != null && !actor.isBlank()
                && dao.updateStatus(id, expected, next, actor);
    }
}
