package kiosk;

import java.time.LocalDateTime;

/**
 * 주문 목록의 한 행. updatedBy는 마지막 변경을 수행한 관리자이다.
 *
 * @param orderId 주문번호
 * @param menu 대표 메뉴 이름과 나머지 건수
 * @param quantity 전체 잔 수
 * @param diningType 매장 또는 포장
 * @param orderedAt 주문 시각
 * @param status 접수, 준비중, 완료 중 하나
 * @param updatedBy 마지막으로 상태를 바꾼 관리자. 바꾼 적이 없으면 null
 * @param total 결제 금액(원)
 * @param method 결제 수단
 * @param itemsJson 품목 JSON 배열
 */
public record OrderDto(int orderId, String menu, int quantity, String diningType,
                       LocalDateTime orderedAt, String status, String updatedBy,
                       int total, String method, String itemsJson) {}
