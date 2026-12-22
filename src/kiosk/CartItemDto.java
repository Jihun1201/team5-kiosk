package kiosk;

/**
 * 결제 시점에 서버가 확인한 메뉴 이름, 선택 옵션과 단가.
 *
 * @param menuId 메뉴 번호
 * @param menuName 결제 당시 메뉴 이름
 * @param options 온도와 크기 및 세트 선택 내용
 * @param quantity 잔 수
 * @param unitPrice 옵션을 포함한 한 잔 가격(원)
 */
public record CartItemDto(int menuId, String menuName, String options, int quantity, int unitPrice) {
    /**
     * 단가에 수량을 곱한다.
     *
     * @return 품목 합계 금액(원)
     */
    public int totalPrice() { return quantity * unitPrice; }
    /**
     * 영수증과 주문 상세에 쓰는 JSON을 만든다.
     *
     * @return 품목 하나의 JSON 객체
     */
    String json() {
        return """
           {"name":%s,"options":%s,"qty":%d,"unit":%d}
           """.formatted(Json.q(menuName),Json.q(options),quantity,unitPrice);
    }
}
