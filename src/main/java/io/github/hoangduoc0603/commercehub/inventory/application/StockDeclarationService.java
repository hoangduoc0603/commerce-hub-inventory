package io.github.hoangduoc0603.commercehub.inventory.application;

import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockDeclarations;
import io.github.hoangduoc0603.commercehub.inventory.domain.StockReason;
import org.springframework.stereotype.Service;

// PHẦN LÕI CASE 3 — chủ repo viết (docs/cases/03-oversell-ledger.md), miễn giữ cổng StockDeclarations.
@Service
class StockDeclarationService implements StockDeclarations {

    @Override
    public void setOnHand(UUID masterSkuId, int expectedOnHand, int onHand, StockReason reason, UUID actorId) {
        throw new UnsupportedOperationException("Case 3: not implemented yet");
    }

    @Override
    public void adjust(UUID masterSkuId, int delta, StockReason reason, UUID actorId) {
        throw new UnsupportedOperationException("Case 3: not implemented yet");
    }
}
