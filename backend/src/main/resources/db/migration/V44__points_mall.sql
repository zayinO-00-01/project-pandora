CREATE TABLE mall_guard (id INT PRIMARY KEY);
INSERT INTO mall_guard VALUES (1);

CREATE TABLE mall_products (
    id INT PRIMARY KEY, name VARCHAR(80) NOT NULL, category VARCHAR(40) NOT NULL,
    price INT NOT NULL, points INT NOT NULL, mixed INT NOT NULL, cash INT NOT NULL,
    stock INT NOT NULL CHECK (stock >= 0)
);
INSERT INTO mall_products VALUES
 (1,'东北大米 5kg','粮油日用',69,1200,800,19,100),
 (2,'菜籽油 5L','粮油日用',129,2200,1500,29,100),
 (3,'小麦面粉 5kg','粮油日用',49,900,600,12,100),
 (4,'双人晚宴券','商务礼遇',999,18000,13000,199,50),
 (5,'iPhone 双机套装','数码',12999,218000,175000,2599,10),
 (6,'iPad','数码',3999,68000,52000,899,20);

CREATE TABLE mall_accounts (
    account_key VARCHAR(32) PRIMARY KEY,
    addresses TEXT NOT NULL, revision BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE mall_orders (
    seq BIGINT AUTO_INCREMENT PRIMARY KEY, id VARCHAR(40) NOT NULL UNIQUE,
    account_key VARCHAR(32) NOT NULL, actor_id BIGINT NOT NULL, request_id CHAR(36) NOT NULL,
    product_id INT NOT NULL, quantity INT NOT NULL, buyer VARCHAR(120) NOT NULL,
    gift VARCHAR(80) NOT NULL, total INT NOT NULL, cash INT NOT NULL, points INT NOT NULL,
    delivery TEXT, method VARCHAR(30) NOT NULL, order_state VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL, expires_at TIMESTAMP NULL, paid_at TIMESTAMP NULL, refunded_at TIMESTAMP NULL,
    UNIQUE (account_key, request_id), FOREIGN KEY (account_key) REFERENCES mall_accounts(account_key),
    FOREIGN KEY (product_id) REFERENCES mall_products(id), FOREIGN KEY (actor_id) REFERENCES users(id)
);
CREATE INDEX idx_mall_expiry ON mall_orders(order_state,expires_at);
CREATE TABLE mall_ledger (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, account_key VARCHAR(32) NOT NULL,
    event_key VARCHAR(80) NOT NULL, title VARCHAR(160) NOT NULL,
    delta INT NOT NULL, held INT NOT NULL, yuan INT NOT NULL, created_at TIMESTAMP NOT NULL,
    UNIQUE (account_key,event_key), FOREIGN KEY (account_key) REFERENCES mall_accounts(account_key)
);
