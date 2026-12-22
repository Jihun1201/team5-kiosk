package kiosk;

import java.sql.SQLException;
import java.util.*;

/**
 * 점주 메뉴 편집 입력을 정규화하고 등록·수정·삭제를 분기한다.
 *
 * @param menus 메뉴를 저장하는 객체
 */
public record MenuAdminController(MenuDao menus) {
    /** 점주가 고를 수 있는 카테고리. 모두 web/english.txt에 번역이 있다. */
    static final List<String> CATEGORIES=List.of("커피","라떼","에이드","스무디");
    /** 점주가 고를 수 있는 추천 키워드. 모두 web/english.txt에 번역이 있다. */
    static final List<String> KEYWORDS=List.of("깔끔한","쌉쌀한","부드러운","고소한","달콤한","상큼한","카페인","카페인 없음");

    /**
     * 입력값의 앞뒤 공백을 없애고 빈 값, 길이, 제어 문자를 검사한다.
     *
     * @param form 요청 입력값
     * @param key 읽을 항목 이름
     * @param limit 허용하는 최대 길이
     * @return 검사를 통과한 값
     */
    private static String field(Map<String,String> form,String key,int limit) {
        String s=form.getOrDefault(key,"").strip();
        Json.require(!s.isBlank() && s.length()<=limit && s.chars().noneMatch(Character::isISOControl));
        return s;
    }

    /**
     * 1 또는 0으로 받은 선택 항목을 읽는다.
     *
     * @param f 요청 입력값
     * @param k 읽을 항목 이름
     * @return 값이 1이면 true
     */
    private static boolean flag(Map<String,String> f,String k) {
        String v=f.get(k);
        Json.require("1".equals(v) || "0".equals(v));
        return "1".equals(v);
    }

    /** 메뉴 그림의 음료 색. 실제 색상 값은 web/shop.js와 web/index.html에 있다. */
    static final List<String> COLORS=List.of("darkBrown","lightBrown","cream","gray","mint","green",
            "yellow","orange","red","pink","purple","sky");

    /**
     * false는 중복 이름, 진행 중인 주문이 있어 삭제할 수 없거나 이미 삭제되었거나 다른 화면에서 먼저 변경한 메뉴를 의미한다.
     *
     * @param form 작업 종류와 메뉴 정보
     * @return 저장하거나 삭제했으면 true
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     * @throws IllegalArgumentException 허용하지 않는 입력값인 경우
     */
    public boolean change(Map<String,String> form) throws SQLException {
        String action=field(form,"action",10);
        boolean create=action.equals("create");
        int id=create?0:Integer.parseInt(field(form,"id",10));
        int rev=create?0:Integer.parseInt(field(form,"rev",10));
        Json.require(create || (id>0 && rev>0));
        if (action.equals("delete")) return menus.delete(id,rev);
        Json.require(create || action.equals("update"));
        String name=field(form,"name",60), category=field(form,"category",20);
        Json.require(!name.startsWith("__deleted__"));
        // 영어 이름은 필수이다. 이 항목이 생기기 전에 등록해 영어 이름이 없는 메뉴만 빈 값으로 저장할 수 있다.
        var before=menus.findAllMenus().stream().filter(m -> !create && m.menuId()==id).findFirst();
        // 목록을 정하기 전에 쓰던 카테고리는 그 메뉴에서만 유지할 수 있다.
        Json.require(CATEGORIES.contains(category) || before.filter(m -> m.category().equals(category)).isPresent());
        boolean old=form.getOrDefault("en","").isBlank() && before.filter(m -> m.englishName().isEmpty()).isPresent();
        String english=old ? "" : field(form,"en",60);
        Json.require(english.codePoints().noneMatch(c -> Character.UnicodeScript.of(c)==Character.UnicodeScript.HANGUL));
        // 색을 고르지 않은 기존 메뉴는 지금 그림을 유지할 수 있다.
        String color=form.getOrDefault("color","");
        Json.require(COLORS.contains(color) || (color.isEmpty() && before.filter(m -> m.color().isEmpty()).isPresent()));
        int price=Integer.parseInt(field(form,"price",5));
        Json.require(price>0 && price<=99999);
        var keys=Arrays.stream(field(form,"keywords",120).split(",",-1))
                .map(String::strip).distinct().toList();
        // 목록을 정하기 전에 쓰던 키워드는 그 메뉴에서만 유지할 수 있다.
        Json.require(keys.stream().allMatch(k -> KEYWORDS.contains(k)
                || before.filter(m -> m.keywords().contains(k)).isPresent()));
        return menus.save(new MenuDto(id,name,category,price,keys,flag(form,"hot"),
                flag(form,"sold"),flag(form,"large"),flag(form,"cookie"),rev,english,color));
    }
}
