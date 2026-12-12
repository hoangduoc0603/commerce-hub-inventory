-- Case 3 (docs/cases/03-oversell-ledger.md): số dư, Reservation, sổ cái, trạng thái giữ tồn theo Order (ADR-0007).
-- Khung do Claude dựng; chủ repo được thêm cột, index, constraint bằng migration mới nếu thiết kế cần.
-- Chạy bằng inventory_migrator sau SET ROLE inventory_owner. Mọi bảng có workspace_id, RLS bật và FORCE (ADR-0010).

ALTER DEFAULT PRIVILEGES FOR ROLE inventory_owner IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO inventory_app;
ALTER DEFAULT PRIVILEGES FOR ROLE inventory_owner IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO inventory_app;

-- Số dư của một (Master SKU, Warehouse) (BR-17). Available = on_hand - reserved, được phép âm (BR-19).
CREATE TABLE stock_item (
    workspace_id  uuid    NOT NULL,
    master_sku_id uuid    NOT NULL,
    warehouse_id  uuid    NOT NULL,
    on_hand       integer NOT NULL DEFAULT 0,
    reserved      integer NOT NULL DEFAULT 0,
    -- BR-21: false tới lần "Đặt số tồn" hoặc "Điều chỉnh" đầu tiên.
    declared      boolean NOT NULL DEFAULT false,
    CONSTRAINT stock_item_pkey PRIMARY KEY (workspace_id, master_sku_id, warehouse_id),
    CONSTRAINT stock_item_reserved_check CHECK (reserved >= 0)
);
ALTER TABLE stock_item ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_item FORCE ROW LEVEL SECURITY;
CREATE POLICY workspace_isolation ON stock_item FOR ALL
    USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
    WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid);

-- Reservation theo dòng đơn. Dòng ghép lại sang SKU khác có một dòng Released cũ và một dòng Open mới.
CREATE TABLE reservation (
    id            uuid        NOT NULL,
    workspace_id  uuid        NOT NULL,
    order_id      uuid        NOT NULL,
    order_line_id uuid        NOT NULL,
    master_sku_id uuid        NOT NULL,
    warehouse_id  uuid        NOT NULL,
    quantity      integer     NOT NULL,
    -- Consumed có từ G4 (BR-27).
    status        text        NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT reservation_pkey PRIMARY KEY (workspace_id, id),
    CONSTRAINT reservation_stock_item_fkey FOREIGN KEY (workspace_id, master_sku_id, warehouse_id)
        REFERENCES stock_item (workspace_id, master_sku_id, warehouse_id),
    CONSTRAINT reservation_quantity_check CHECK (quantity > 0),
    CONSTRAINT reservation_status_check CHECK (status IN ('Open', 'Released', 'Consumed'))
);
-- BR-20: mỗi dòng đơn có tối đa một Reservation đang mở.
CREATE UNIQUE INDEX reservation_open_line_key ON reservation (workspace_id, order_line_id) WHERE status = 'Open';
CREATE INDEX reservation_order_idx ON reservation (workspace_id, order_id);
CREATE INDEX reservation_open_item_idx ON reservation (workspace_id, master_sku_id, warehouse_id)
    WHERE status = 'Open';
ALTER TABLE reservation ENABLE ROW LEVEL SECURITY;
ALTER TABLE reservation FORCE ROW LEVEL SECURITY;
CREATE POLICY workspace_isolation ON reservation FOR ALL
    USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
    WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid);

-- Sổ cái (BR-28).
CREATE TABLE ledger_entry (
    id              bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    workspace_id    uuid        NOT NULL,
    master_sku_id   uuid        NOT NULL,
    warehouse_id    uuid        NOT NULL,
    type            text        NOT NULL,
    on_hand_delta   integer     NOT NULL,
    reserved_delta  integer     NOT NULL,
    -- Có với RESERVE, RELEASE.
    order_id        uuid,
    order_line_id   uuid,
    -- Có với DECLARE, ADJUST.
    reason          text,
    note            text,
    -- Account của Member thực hiện. NULL: hệ thống.
    actor_id        uuid,
    -- BR-19, N5: chỉ số Oversell đếm từ cột này.
    caused_oversell boolean     NOT NULL DEFAULT false,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ledger_entry_stock_item_fkey FOREIGN KEY (workspace_id, master_sku_id, warehouse_id)
        REFERENCES stock_item (workspace_id, master_sku_id, warehouse_id),
    CONSTRAINT ledger_entry_type_check CHECK (type IN ('RESERVE', 'RELEASE', 'DECLARE', 'ADJUST')),
    CONSTRAINT ledger_entry_reason_check CHECK (reason IN ('STOCKTAKE', 'RECEIPT', 'DAMAGE', 'OTHER'))
);
CREATE INDEX ledger_entry_item_idx ON ledger_entry (workspace_id, master_sku_id, warehouse_id, id);
-- BR-28: chỉ thêm. Chặn ở quyền, không dựa vào code.
REVOKE UPDATE, DELETE ON ledger_entry FROM inventory_app;
ALTER TABLE ledger_entry ENABLE ROW LEVEL SECURITY;
ALTER TABLE ledger_entry FORCE ROW LEVEL SECURITY;
CREATE POLICY workspace_isolation ON ledger_entry FOR ALL
    USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
    WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid);

-- Trạng thái giữ tồn theo Order: bản nhu cầu đã áp (BR-20) và cờ Short order (BR-19).
CREATE TABLE order_inventory_state (
    workspace_id  uuid    NOT NULL,
    order_id      uuid    NOT NULL,
    order_version bigint  NOT NULL,
    short_order   boolean NOT NULL DEFAULT false,
    CONSTRAINT order_inventory_state_pkey PRIMARY KEY (workspace_id, order_id)
);
ALTER TABLE order_inventory_state ENABLE ROW LEVEL SECURITY;
ALTER TABLE order_inventory_state FORCE ROW LEVEL SECURITY;
CREATE POLICY workspace_isolation ON order_inventory_state FOR ALL
    USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
    WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid);
