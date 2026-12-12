package io.github.hoangduoc0603.commercehub.inventory.application.port.in;

// Cổng vào của consumer order.stock-demands (nối Kafka khi kết case). Nơi gọi đã gắn Workspace bằng CurrentWorkspace.
public interface StockDemands {

    // Giữ và nhả tồn cho tới khi Reservation của Order khớp với event (F4.2a, F4.2b, BR-16, BR-18, BR-20).
    void apply(OrderStockDemandChanged event);
}
