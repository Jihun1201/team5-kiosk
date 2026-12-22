package kiosk;

import java.util.*;
import java.sql.SQLException;

/**
 * 5조 취향 기반 음료 추천. 정렬 후 3위의 동점자까지 보존한다.
 *
 * @param menus 메뉴를 읽는 객체
 * @param orders 판매량을 읽는 객체
 */
public record RecommendController(MenuDao menus, OrderDao orders) {
    /**
     * 메뉴의 기본 가격이 고른 가격대에 드는지 확인한다.
     *
     * @param price 기본 가격(원)
     * @param range 가격대(all, low, mid, high)
     * @return 가격대에 들면 true
     * @throws IllegalArgumentException 정해지지 않은 가격대인 경우
     */
    static boolean filterByPrice(int price, String range) {
        return switch (range) {
            case "all" -> true;
            case "low" -> price < 4000;
            case "mid" -> price >= 4000 && price < 5000;
            case "high" -> price >= 5000;
            default -> throw new IllegalArgumentException();
        };
    }

    /**
     * 가격과 품절 여부를 먼저 확인한다. 완전 일치가 네 종류 이상이면 판매량 조회도 생략한다.
     *
     * @param range 가격대
     * @param keys 손님이 고른 키워드
     * @return 추천 음료. 모든 키워드가 맞는 음료가 먼저 나온다
     * @throws SQLException 데이터베이스 처리에 실패한 경우
     * @throws IllegalArgumentException 키워드가 없거나 메뉴에 없는 키워드 또는 정해지지 않은 가격대인 경우
     */
    public List<RecommendDto> recommend(String range, Set<String> keys) throws SQLException {
        var catalog=menus.findAllMenus();
        var allowed=new HashSet<String>();
        catalog.forEach(m -> allowed.addAll(m.keywords()));
        Json.require(!keys.isEmpty() && allowed.containsAll(keys));
        var full=new ArrayList<RecommendDto>();
        var partial=new ArrayList<RecommendDto>();
        for (var m : catalog) {
            if (m.isSoldOut() || !filterByPrice(m.price(), range)) continue;
            var matches=m.keywords().stream().filter(keys::contains).toList();
            if (matches.isEmpty()) continue;
            (matches.size()==keys.size() ? full : partial).add(new RecommendDto(m,matches,0));
        }
        if (full.size() < 4 && !partial.isEmpty()) {
            var sales=orders.findSalesByMenuIds(partial.stream().map(d -> d.menu().menuId()).toList());
            var scored=partial.stream().map(d -> new RecommendDto(d.menu(),d.matchedKeywords(),
                    sales.getOrDefault(d.menu().menuId(),0))).toList();
            full.addAll(selectTopRanked(scored));
        }
        return List.copyOf(full);
    }

    /**
     * 일치한 키워드 수와 판매량이 많은 순서로 정렬해 3위까지 고른다. 3위와 동점이면 모두 남긴다.
     *
     * @param choices 일부 키워드만 맞는 음료
     * @return 상위 음료
     */
    static List<RecommendDto> selectTopRanked(List<RecommendDto> choices) {
        var rank=Comparator.<RecommendDto>comparingInt(d -> d.matchedKeywords().size())
                .thenComparingInt(RecommendDto::sales).reversed();
        var sorted=choices.stream().sorted(rank).toList();
        if (sorted.size()<=3) return sorted;
        return sorted.stream().takeWhile(d -> rank.compare(d,sorted.get(2))<=0).toList();
    }
}
