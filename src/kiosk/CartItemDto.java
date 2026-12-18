package kiosk;

/** 결제 시점에 서버가 확인한 메뉴 이름, 선택 옵션과 단가. */
public record CartItemDto(int menuId, String menuName, String options, int quantity, int unitPrice) {
    public int totalPrice() { return quantity * unitPrice; }
    String json() {
        return """
           {"name":%s,"options":%s,"qty":%d,"unit":%d}
           """.formatted(Json.q(menuName),Json.q(options),quantity,unitPrice);
    }
}
