package kiosk;

import java.util.List;

/**
 * 일치한 단어를 추천 이유로 표시한다. 판매량은 동점 비교용이다.
 *
 * @param menu 추천한 메뉴
 * @param matchedKeywords 고른 키워드 중 일치한 것
 * @param sales 판매 잔 수. 모든 키워드가 맞는 음료는 순위를 매기지 않아 0이다
 */
public record RecommendDto(MenuDto menu, List<String> matchedKeywords, int sales) {
    /**
     * 추천 결과로 보낼 JSON을 만든다.
     *
     * @return 메뉴 번호와 일치한 키워드를 담은 JSON 객체
     */
    String json() {
        return """
            {"id":%d,"matches":%s}
            """.formatted(menu.menuId(),Json.strings(matchedKeywords));
    }
}
