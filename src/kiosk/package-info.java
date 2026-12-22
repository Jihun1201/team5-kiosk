/**
 * 5조 무인 주문 키오스크의 서버 코드.
 *
 * <p>Server가 요청을 받는다. 규칙 검사가 필요한 기능은 Controller가 처리하고 메뉴 조회와 매출 집계는 Dao를 바로 호출한다.
 * Dao는 H2 데이터베이스를 읽고 쓰며 결제한 주문은 CheckoutController가 직접 저장한다. Dto는 주고받는 값을 담는다.</p>
 */
package kiosk;
