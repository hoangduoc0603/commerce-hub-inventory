package io.github.hoangduoc0603.commercehub.inventory.application;

import io.github.hoangduoc0603.commercehub.inventory.application.port.in.OrderStockDemandChanged;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockDemands;
import org.springframework.stereotype.Service;

// PHẦN LÕI CASE 3 — chủ repo viết (docs/cases/03-oversell-ledger.md).
// Được tự do thêm port out, repository JdbcClient, class dùng chung với StockDeclarationService, miễn giữ cổng
// StockDemands.
@Service
class StockDemandService implements StockDemands {

    @Override
    public void apply(OrderStockDemandChanged event) {
        throw new UnsupportedOperationException("Case 3: not implemented yet");
    }
}
