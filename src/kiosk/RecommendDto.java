package kiosk;

import java.util.List;

/** 일치한 단어를 추천 이유로 표시한다. 판매량은 동점 비교용이다. */
public record RecommendDto(MenuDto menu, List<String> matchedKeywords, int sales) {
    String json() {
        return """
            {"id":%d,"matches":%s}
            """.formatted(menu.menuId(),Json.strings(matchedKeywords));
    }
}
