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

-- Existing 101–107 orders keep their timestamps, status and owner.
ALTER TABLE orders ADD COLUMN IF NOT EXISTS total INT DEFAULT 0 NOT NULL;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS method VARCHAR(12);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS ticket VARCHAR(36);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS request_hash VARCHAR(64);
CREATE UNIQUE INDEX IF NOT EXISTS unique_ticket ON orders(ticket);
CREATE SEQUENCE IF NOT EXISTS order_number START WITH 108;
CREATE TABLE IF NOT EXISTS menus (
  menu_id INT PRIMARY KEY, name VARCHAR(60) UNIQUE NOT NULL,
  category VARCHAR(20) NOT NULL, price INT NOT NULL CHECK(price > 0),
  keywords VARCHAR(120) NOT NULL, hot BOOLEAN NOT NULL, sold_out BOOLEAN NOT NULL
);
ALTER TABLE menus ADD COLUMN IF NOT EXISTS large_ok BOOLEAN DEFAULT TRUE NOT NULL;
ALTER TABLE menus ADD COLUMN IF NOT EXISTS cookie_ok BOOLEAN DEFAULT TRUE NOT NULL;
ALTER TABLE menus ADD COLUMN IF NOT EXISTS deleted BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE menus ADD COLUMN IF NOT EXISTS revision INT DEFAULT 1 NOT NULL;
ALTER TABLE menus ADD COLUMN IF NOT EXISTS name_en VARCHAR(60) DEFAULT '' NOT NULL;
ALTER TABLE menus ADD COLUMN IF NOT EXISTS color VARCHAR(12) DEFAULT '' NOT NULL;
CREATE SEQUENCE IF NOT EXISTS menu_number START WITH 15;
INSERT INTO menus(menu_id,name,category,price,keywords,hot,sold_out) SELECT * FROM (VALUES
  (1,'아메리카노','커피',3200,'깔끔한,쌉쌀한,카페인',TRUE,FALSE),
  (2,'카페 라떼','커피',4000,'부드러운,고소한,카페인',TRUE,FALSE),
  (3,'바닐라 라떼','커피',4600,'달콤한,부드러운,카페인',TRUE,FALSE),
  (4,'카페 모카','커피',4800,'달콤한,쌉쌀한,카페인',TRUE,FALSE),
  (5,'헤이즐넛 라떼','커피',4700,'고소한,달콤한,카페인',TRUE,FALSE),
  (6,'말차 라떼','라떼',4900,'쌉쌀한,부드러운,카페인',TRUE,FALSE),
  (7,'초코 라떼','라떼',4200,'달콤한,부드러운,카페인',TRUE,FALSE),
  (8,'흑임자 라떼','라떼',5100,'고소한,부드러운,카페인 없음',TRUE,FALSE),
  (9,'자몽 에이드','에이드',4500,'상큼한,쌉쌀한,카페인 없음',FALSE,FALSE),
  (10,'레몬 에이드','에이드',3900,'상큼한,깔끔한,카페인 없음',FALSE,FALSE),
  (11,'청포도 에이드','에이드',4800,'상큼한,달콤한,카페인 없음',FALSE,FALSE),
  (12,'딸기 스무디','스무디',5300,'상큼한,달콤한,부드러운,카페인 없음',FALSE,FALSE),
  (13,'망고 스무디','스무디',5400,'달콤한,부드러운,카페인 없음',FALSE,FALSE),
  (14,'블루베리 스무디','스무디',5500,'상큼한,달콤한,카페인 없음',FALSE,TRUE)
) AS m(id,n,c,p,k,h,s) WHERE NOT EXISTS(SELECT 1 FROM menus WHERE menu_id=m.id);
-- 영어 이름이 비어 있는 기본 메뉴만 채운다. 점주가 이름이나 영어 이름을 바꾼 메뉴는 유지한다.
MERGE INTO menus t USING (VALUES
  (1,'아메리카노','Americano'),
  (2,'카페 라떼','Caffè Latte'),
  (3,'바닐라 라떼','Vanilla Latte'),
  (4,'카페 모카','Caffè Mocha'),
  (5,'헤이즐넛 라떼','Hazelnut Latte'),
  (6,'말차 라떼','Matcha Latte'),
  (7,'초코 라떼','Chocolate Latte'),
  (8,'흑임자 라떼','Black Sesame Latte'),
  (9,'자몽 에이드','Sparkling Grapefruit'),
  (10,'레몬 에이드','Sparkling Lemon'),
  (11,'청포도 에이드','Sparkling Green Grape'),
  (12,'딸기 스무디','Strawberry Smoothie'),
  (13,'망고 스무디','Mango Smoothie'),
  (14,'블루베리 스무디','Blueberry Smoothie')
) AS e(id,n,en) ON t.menu_id=e.id AND t.name=e.n AND t.name_en=''
WHEN MATCHED THEN UPDATE SET name_en=e.en;
CREATE TABLE IF NOT EXISTS order_items (
  order_id INT REFERENCES orders(order_id), line_no INT,
  menu_id INT NOT NULL REFERENCES menus(menu_id), name VARCHAR(60) NOT NULL,
  options VARCHAR(120) NOT NULL, qty INT NOT NULL CHECK(qty BETWEEN 1 AND 20),
  unit_price INT NOT NULL CHECK(unit_price > 0), PRIMARY KEY(order_id,line_no)
);
CREATE INDEX IF NOT EXISTS sales_date ON orders(ordered_at);


-- 초기 예시 주문 101~107번에도 결제 기록을 넣어 주문 목록과 매출 통계가 일치하게 한다.
-- 이미 만든 DB도 주문 상태와 시각은 그대로 두고, 결제 기록이 없을 때만 한 번 추가한다.
INSERT INTO order_items(order_id,line_no,menu_id,name,options,qty,unit_price)
SELECT s.id, 1, s.menu, s.item, '아이스 · 레귤러 · 단품', o.quantity, s.price
FROM (VALUES
 (101,1,'아메리카노',3200),
 (102,3,'바닐라 라떼',4600),
 (103,6,'말차 라떼',4900),
 (104,2,'카페 라떼',4000),
 (105,9,'자몽 에이드',4500),
 (106,1,'아메리카노',3200),
 (107,12,'딸기 스무디',5300)
) AS s(id,menu,item,price)
JOIN orders o ON o.order_id = s.id
WHERE o.ticket IS NULL AND NOT EXISTS (SELECT 1 FROM order_items i WHERE i.order_id = s.id);
UPDATE orders o SET
  total = (SELECT SUM(i.qty * i.unit_price) FROM order_items i WHERE i.order_id = o.order_id),
  method = CASE WHEN o.order_id IN (102,105,107) THEN 'pay' ELSE 'card' END,
  ticket = CAST(RANDOM_UUID() AS VARCHAR)
WHERE o.order_id BETWEEN 101 AND 107 AND o.ticket IS NULL
  AND EXISTS (SELECT 1 FROM order_items i WHERE i.order_id = o.order_id);
