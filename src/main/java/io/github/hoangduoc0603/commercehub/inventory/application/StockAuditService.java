package io.github.hoangduoc0603.commercehub.inventory.application;

import java.util.List;

import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockAudit;
import org.springframework.stereotype.Service;

// PHẦN LÕI CASE 3 — chủ repo viết (docs/cases/03-oversell-ledger.md), miễn giữ cổng StockAudit.
@Service
class StockAuditService implements StockAudit {

    @Override
    public List<Violation> findViolations() {
        throw new UnsupportedOperationException("Case 3: not implemented yet");
    }
}
