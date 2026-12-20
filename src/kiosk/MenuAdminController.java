package kiosk;

import java.sql.SQLException;
import java.util.*;

/** 점주 메뉴 편집 입력을 정규화하고 등록·수정·삭제를 분기한다. */
public record MenuAdminController(MenuDao menus) {
    private static String field(Map<String,String> form,String key,int limit) {
        String s=form.getOrDefault(key,"").strip();
        Json.require(!s.isBlank() && s.length()<=limit && s.chars().noneMatch(Character::isISOControl));
        return s;
    }

    private static boolean flag(Map<String,String> f,String k) {
        String v=f.get(k);
        Json.require("1".equals(v) || "0".equals(v));
        return "1".equals(v);
    }

    /** false는 중복 이름, 진행 중인 주문이 있어 삭제할 수 없거나 이미 삭제되었거나 다른 화면에서 먼저 변경한 메뉴를 의미한다. */
    public boolean change(Map<String,String> form) throws SQLException {
        String action=field(form,"action",10);
        boolean create=action.equals("create");
        int id=create?0:Integer.parseInt(field(form,"id",10));
        int rev=create?0:Integer.parseInt(field(form,"rev",10));
        Json.require(create || (id>0 && rev>0));
        if (action.equals("delete")) return menus.delete(id,rev);
        Json.require(create || action.equals("update"));
        String name=field(form,"name",60), category=field(form,"category",20);
        Json.require(!name.startsWith("__deleted__") && !category.equals("전체"));
        // 영어 이름은 필수이다. 이 항목이 생기기 전에 등록한 메뉴만 빈 값으로 품절 상태를 바꿀 수 있다.
        boolean old=!create && form.getOrDefault("en","").isBlank() && menus.findAllMenus().stream()
                .anyMatch(m -> m.menuId()==id && m.englishName().isEmpty());
        String english=old ? "" : field(form,"en",60);
        Json.require(english.codePoints().noneMatch(c -> Character.UnicodeScript.of(c)==Character.UnicodeScript.HANGUL));
        int price=Integer.parseInt(field(form,"price",5));
        Json.require(price>0 && price<=99999);
        var keys=Arrays.stream(field(form,"keywords",120).split(",",-1))
                .map(String::strip).distinct().toList();
        Json.require(keys.stream().noneMatch(String::isBlank));
        return menus.save(new MenuDto(id,name,category,price,keys,flag(form,"hot"),
                flag(form,"sold"),flag(form,"large"),flag(form,"cookie"),rev,english));
    }
}
