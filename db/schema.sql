CREATE TABLE IF NOT EXISTS admins (
  admin_id VARCHAR(40) PRIMARY KEY,
  password_hash VARCHAR(160) NOT NULL
);
CREATE TABLE IF NOT EXISTS orders (
  order_id INT PRIMARY KEY,
  menu VARCHAR(100) NOT NULL,
  quantity INT NOT NULL CHECK(quantity > 0),
  dining_type VARCHAR(8) NOT NULL CHECK(dining_type IN ('매장','포장')),
  ordered_at TIMESTAMP NOT NULL,
  status VARCHAR(8) NOT NULL CHECK(status IN ('접수','준비중','완료')),
  updated_by VARCHAR(40) REFERENCES admins(admin_id)
);
-- 최초 주문만 삽입한다. 재실행할 때 기존 상태와 시각을 유지한다.
INSERT INTO orders(order_id, menu, quantity, dining_type, ordered_at, status)
SELECT id, item, qty, kind, DATEADD('MINUTE', -mins, CURRENT_TIMESTAMP), stage
FROM (VALUES
 (101,'아이스 아메리카노',2,'포장',23,'완료'),
 (102,'바닐라 라떼',1,'매장',18,'완료'),
 (103,'말차 라떼',1,'포장',12,'준비중'),
 (104,'카페 라떼',2,'매장',9,'준비중'),
 (105,'자몽 에이드',1,'포장',6,'접수'),
 (106,'아이스 아메리카노',3,'매장',3,'접수'),
 (107,'딸기 스무디',1,'포장',1,'접수')
) AS sample(id,item,qty,kind,mins,stage)
WHERE NOT EXISTS (SELECT 1 FROM orders WHERE order_id = id);

