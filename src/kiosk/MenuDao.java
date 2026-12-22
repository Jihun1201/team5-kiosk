package kiosk;

import java.sql.*;
import java.util.*;

/**
 * H2의 메뉴를 조회하고 등록, 수정, 삭제한다. 추천 키워드는 메뉴와 함께 읽는다.
 *
 * @param db 연결을 제공하는 데이터베이스
 */
public record MenuDao(Database db) {
    /**
     * 삭제한 메뉴를 빼고 ID 순서로 반환한다. 품절 메뉴는 화면에 표시할 수 있도록 포함한다.
     *
     * @return 메뉴 목록
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
    public List<MenuDto> findAllMenus() throws SQLException {
        try (var c=db.open(); var st=c.createStatement();
             var rs=st.executeQuery("SELECT * FROM menus WHERE NOT deleted ORDER BY menu_id")) {
            var result=new ArrayList<MenuDto>();
            while (rs.next()) result.add(new MenuDto(rs.getInt("menu_id"),rs.getString("name"),
                    rs.getString("category"),rs.getInt("price"),List.of(rs.getString("keywords").split(",")),
                    rs.getBoolean("hot"),rs.getBoolean("sold_out"),rs.getBoolean("large_ok"),
                    rs.getBoolean("cookie_ok"),rs.getInt("revision"),rs.getString("name_en"),rs.getString("color")));
            return List.copyOf(result);
        }
    }

    /**
     * 등록은 새 번호, 수정은 읽었던 버전과 일치하는 행에만 적용한다.
     *
     * @param menu 저장할 메뉴. 번호가 0이면 새로 등록한다
     * @return 저장했으면 true, 이름이 겹치거나 버전이 다르면 false
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
    public boolean save(MenuDto menu) throws SQLException {
        boolean create=menu.menuId()==0;
        String sql=create ? """
            INSERT INTO menus(menu_id,name,category,price,keywords,hot,sold_out,large_ok,cookie_ok,name_en,color)
            VALUES(NEXT VALUE FOR menu_number,?,?,?,?,?,?,?,?,?,?)
            """ : """
            UPDATE menus SET name=?, category=?, price=?, keywords=?, hot=?, sold_out=?,
              large_ok=?, cookie_ok=?, name_en=?, color=?, revision=revision+1
            WHERE menu_id=? AND revision=? AND NOT deleted
            """;
        try (var c=db.open(); var ps=c.prepareStatement(sql)) {
            ps.setString(1,menu.menuName()); ps.setString(2,menu.category());
            ps.setInt(3,menu.price()); ps.setString(4,String.join(",",menu.keywords()));
            ps.setBoolean(5,menu.hot()); ps.setBoolean(6,menu.isSoldOut());
            ps.setBoolean(7,menu.large()); ps.setBoolean(8,menu.cookie());
            ps.setString(9,menu.englishName()); ps.setString(10,menu.color());
            if (!create) { ps.setInt(11,menu.menuId()); ps.setInt(12,menu.revision()); }
            return ps.executeUpdate()==1;
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) return false;
            throw e;
        }
    }

    /**
     * 접수·준비중 주문에 포함된 메뉴는 삭제하지 않고 false를 반환한다.
     * 주문 상세의 외래키를 보존하고 기존 이름을 새 메뉴에 다시 사용할 수 있게 한다.
     *
     * @param id 메뉴 번호
     * @param rev 화면에서 읽었던 메뉴 버전
     * @return 삭제했으면 true
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     */
    public boolean delete(int id,int rev) throws SQLException {
        try (var c=db.open(); var ps=c.prepareStatement("""
                UPDATE menus SET deleted=TRUE, name=CONCAT('__deleted__',menu_id), revision=revision+1
                WHERE menu_id=? AND revision=? AND NOT deleted
                  AND NOT EXISTS (SELECT 1 FROM order_items i JOIN orders o ON o.order_id=i.order_id
                    WHERE i.menu_id=? AND o.status<>'완료')
                """)) {
            ps.setInt(1,id); ps.setInt(2,rev); ps.setInt(3,id);
            return ps.executeUpdate()==1;
        }
    }
}
