package io.github.hoangduoc0603.commercehub.inventory.domain;

// Loại bút toán (BR-28): giữ, nhả, khai báo, điều chỉnh. "Trừ" có từ G4 (BR-27).
public enum LedgerEntryType {
    RESERVE, RELEASE, DECLARE, ADJUST
}
