package kiosk;

import java.sql.SQLException;
import java.util.List;

/**
 * SYS02-003 중 주문 내역 조회와 상태 전이 규칙을 담당한다.
 *
 * @param dao 주문을 읽고 저장하는 객체
 */
public record OrderController(OrderDao dao) {
    /**
     * 최신 주문부터 조회한다.
     *
     * @return 주문 목록
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
    public List<OrderDto> getOrders() throws SQLException {
        return dao.findAll();
    }

    /**
     * 접수 → 준비중 → 완료만 허용한다. 이미 바뀌었거나 없는 주문은 false이다.
     *
     * @param id 주문번호
     * @param expected 화면에서 읽었던 상태
     * @param next 바꿀 상태
     * @param actor 변경하는 관리자 아이디
     * @return 상태를 바꿨으면 true
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
    public boolean changeStatus(int id, String expected, String next, String actor) throws SQLException {
        boolean legal = ("접수".equals(expected) && "준비중".equals(next))
                     || ("준비중".equals(expected) && "완료".equals(next));
        return legal && id > 0 && actor != null && !actor.isBlank()
                && dao.updateStatus(id, expected, next, actor);
    }
}
