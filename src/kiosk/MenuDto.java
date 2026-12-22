package kiosk;

import java.util.List;

/**
 * 매장에서 판매하는 음료와 추천용 특성. englishName은 영어 이름을 받기 전에 등록한 메뉴이면 빈 문자열이다. color가 비어 있으면 기본 그림을 쓴다.
 *
 * @param menuId 메뉴 번호
 * @param menuName 메뉴 이름
 * @param category 카테고리
 * @param price 기본 가격(원)
 * @param keywords 추천에 쓰는 키워드
 * @param hot 핫 선택 가능 여부
 * @param isSoldOut 품절 여부
 * @param large 라지 선택 가능 여부
 * @param cookie 쿠키 세트 선택 가능 여부
 * @param revision 저장할 때마다 1씩 늘어나는 버전
 * @param englishName 영어 이름
 * @param color 메뉴 그림의 음료 색 이름
 */
public record MenuDto(int menuId, String menuName, String category, int price,
                      List<String> keywords, boolean hot, boolean isSoldOut,
                      boolean large, boolean cookie, int revision, String englishName, String color) {
    /**
     * 손님과 점주 화면에 보낼 JSON을 만든다.
     *
     * @return 메뉴 하나의 JSON 객체
     */
    String json() {
        return """
          {"id":%d,"name":%s,"category":%s,"price":%d,"keywords":%s,"hot":%b,"sold":%b,"large":%b,"cookie":%b,"rev":%d,"en":%s,"color":%s}
          """.formatted(menuId, Json.q(menuName), Json.q(category), price, Json.strings(keywords),
                  hot, isSoldOut, large, cookie, revision, Json.q(englishName), Json.q(color));
    }
}
