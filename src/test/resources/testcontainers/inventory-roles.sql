-- Role và database của inventory cho Testcontainers (case 3), chép mẫu order-roles.sql. Chạy một lần bằng superuser
-- "test" trên database "inventory". Role _lookup thêm khi job BR-29 chạy qua mọi Workspace.

CREATE ROLE inventory_owner NOLOGIN;
CREATE ROLE inventory_migrator LOGIN PASSWORD 'inventory_migrator_test' CONNECTION LIMIT 2 IN ROLE inventory_owner;
CREATE ROLE inventory_app LOGIN PASSWORD 'inventory_app_test' CONNECTION LIMIT 10;

-- Chờ khóa tối đa 2 s rồi báo lỗi 55P03, thay vì chờ mãi (cùng giá trị với order). Deadlock được PostgreSQL phát hiện
-- sau deadlock_timeout (mặc định 1 s), nên lỗi 40P01 tới trước 55P03.
ALTER ROLE inventory_app SET lock_timeout = '2s';

ALTER DATABASE inventory OWNER TO inventory_owner;
