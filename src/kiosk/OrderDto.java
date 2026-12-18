package kiosk;

import java.time.LocalDateTime;

/** 주문 목록의 한 행. updatedBy는 마지막 변경을 수행한 관리자이다. */
public record OrderDto(int orderId, String menu, int quantity, String diningType,
                       LocalDateTime orderedAt, String status, String updatedBy,
                       int total, String method, String itemsJson) {}
