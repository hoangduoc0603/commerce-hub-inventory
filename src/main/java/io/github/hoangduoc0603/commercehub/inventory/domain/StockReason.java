package io.github.hoangduoc0603.commercehub.inventory.domain;

// Lý do khai báo, điều chỉnh tồn (F4.1b): kiểm kê, nhập hàng, hư hỏng, khác.
public enum StockReason {
    STOCKTAKE, RECEIPT, DAMAGE, OTHER
}
