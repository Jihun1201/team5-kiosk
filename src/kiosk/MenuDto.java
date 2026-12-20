package kiosk;

import java.util.List;

/** 매장에서 판매하는 음료와 추천용 특성. englishName은 영어 이름을 받기 전에 등록한 메뉴이면 빈 문자열이다. color가 비어 있으면 기본 그림을 쓴다. */
public record MenuDto(int menuId, String menuName, String category, int price,
                      List<String> keywords, boolean hot, boolean isSoldOut,
                      boolean large, boolean cookie, int revision, String englishName, String color) {
    String json() {
        return """
          {"id":%d,"name":%s,"category":%s,"price":%d,"keywords":%s,"hot":%b,"sold":%b,"large":%b,"cookie":%b,"rev":%d,"en":%s,"color":%s}
          """.formatted(menuId, Json.q(menuName), Json.q(category), price, Json.strings(keywords),
                  hot, isSoldOut, large, cookie, revision, Json.q(englishName), Json.q(color));
    }
}
