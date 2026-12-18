package kiosk;

import java.util.List;

/** 매장에서 판매하는 음료와 추천용 특성. */
public record MenuDto(int menuId, String menuName, String category, int price,
                      List<String> keywords, boolean hot, boolean isSoldOut,
                      boolean large, boolean cookie, int revision) {
    String json() {
        return """
          {"id":%d,"name":%s,"category":%s,"price":%d,"keywords":%s,"hot":%b,"sold":%b,"large":%b,"cookie":%b,"rev":%d}
          """.formatted(menuId, Json.q(menuName), Json.q(category), price, Json.strings(keywords),
                  hot, isSoldOut, large, cookie, revision);
    }
}
