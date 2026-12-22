package kiosk;

import java.sql.SQLException;
import java.util.*;

/**
 * 장바구니 요청을 검증한다. 단가는 브라우저에서 받지 않고 서버가 산정한다.
 *
 * @param menus 현재 메뉴를 읽는 객체
 */
public record CartController(MenuDao menus) {
    /**
     * 한 행은 메뉴 ID, 수량, 온도, 크기, 쿠키 세트 여부, 메뉴 버전 순이다. 기존 5열 요청도 지원한다.
     *
     * @param items 세미콜론으로 구분한 장바구니 행
     * @return 이름과 옵션 및 단가를 서버가 확정한 품목 목록
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     * @throws IllegalArgumentException 품절, 허용하지 않는 옵션이나 수량, 중복된 행, 바뀐 메뉴 버전, 30행을 넘는 요청인 경우
     */
    public List<CartItemDto> validate(String items) throws SQLException {
        var rows=items.split(";",-1);
        Json.require(rows.length<=30);
        var catalog=new HashMap<Integer,MenuDto>();
        menus.findAllMenus().forEach(m -> catalog.put(m.menuId(),m));
        var checked=new ArrayList<CartItemDto>();
        var seen=new HashSet<String>();
        for (String row : rows) {
            String[] p=row.split(",",-1);
            Json.require(p.length==5 || p.length==6);
            var m=catalog.get(Integer.parseInt(p[0]));
            int qty=Integer.parseInt(p[1]);
            Json.require(m!=null && !m.isSoldOut() && qty>=1 && qty<=20);
            Json.require(p.length==5 || m.revision()==Integer.parseInt(p[5]));
            Json.require(p[2].equals("ice") || (m.hot() && p[2].equals("hot")));
            Json.require(Set.of("R","L").contains(p[3]) && Set.of("0","1").contains(p[4]));
            Json.require(seen.add(m.menuId()+":"+p[2]+p[3]+p[4]));
            boolean large=p[3].equals("L"), cookie=p[4].equals("1");
            Json.require((!large || m.large()) && (!cookie || m.cookie()));
            String option=(p[2].equals("ice")?"아이스":"핫")+" · "+(large?"라지":"레귤러")
                    +(cookie?" · 쿠키 세트":" · 단품");
            checked.add(new CartItemDto(m.menuId(),m.menuName(),option,qty,
                    m.price()+(large?700:0)+(cookie?1500:0)));
        }
        return List.copyOf(checked);
    }
}
