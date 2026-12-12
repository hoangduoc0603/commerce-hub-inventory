package io.github.hoangduoc0603.commercehub.inventory.application.port.out;

import io.github.hoangduoc0603.commercehub.inventory.domain.LedgerEntry;

public interface LedgerRepository {

    void append(LedgerEntry entry);
}
