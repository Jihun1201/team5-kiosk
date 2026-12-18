package kiosk;

import java.sql.*;
import java.util.*;

/** H2의 메뉴와 추천 키워드를 같은 스냅샷으로 읽는다. */
public record MenuDao(Database db) {
    /** 품절 메뉴도 표시할 수 있도록 모든 메뉴를 ID 순서로 반환한다. */
    public List<MenuDto> findAllMenus() throws SQLException {
        try (var c=db.open(); var st=c.createStatement();
             var rs=st.executeQuery("SELECT * FROM menus ORDER BY menu_id")) {
            var result=new ArrayList<MenuDto>();
            while (rs.next()) result.add(new MenuDto(rs.getInt("menu_id"),rs.getString("name"),
                    rs.getString("category"),rs.getInt("price"),List.of(rs.getString("keywords").split(",")),
                    rs.getBoolean("hot"),rs.getBoolean("sold_out")));
            return List.copyOf(result);
        }
    }
}
