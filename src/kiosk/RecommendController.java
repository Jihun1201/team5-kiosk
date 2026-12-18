package kiosk;

import java.util.*;
import java.sql.SQLException;

/** 5조 취향 기반 음료 추천. 정렬 후 3위의 동점자까지 보존한다. */
public record RecommendController(MenuDao menus, OrderDao orders) {
    static boolean filterByPrice(int price, String range) {
        return switch (range) {
            case "all" -> true;
            case "low" -> price < 4000;
            case "mid" -> price >= 4000 && price < 5000;
            case "high" -> price >= 5000;
            default -> throw new IllegalArgumentException();
        };
    }

    /** 가격과 품절 여부를 먼저 확인한다. 완전 일치가 네 종류 이상이면 판매량 조회도 생략한다. */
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

    static List<RecommendDto> selectTopRanked(List<RecommendDto> choices) {
        var rank=Comparator.<RecommendDto>comparingInt(d -> d.matchedKeywords().size())
                .thenComparingInt(RecommendDto::sales).reversed();
        var sorted=choices.stream().sorted(rank).toList();
        if (sorted.size()<=3) return sorted;
        return sorted.stream().takeWhile(d -> rank.compare(d,sorted.get(2))<=0).toList();
    }
}
