package io.github.hoangduoc0603.commercehub.inventory;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.hoangduoc0603.commercehub.inventory.application.CurrentWorkspace;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

// BR-28: role runtime không sửa, không xóa được bút toán (quyền trong migration). Phần của Claude, xanh sẵn.
class LedgerAppendOnlyTests extends InventoryTestSupport {

    @Autowired
    JdbcClient jdbc;

    @ParameterizedTest
    @ValueSource(strings = {"update ledger_entry set on_hand_delta = 0", "delete from ledger_entry"})
    void BR28_runtimeRoleCannotChangeTheLedger(String statement) {
        assertThatThrownBy(() -> CurrentWorkspace.callIn(workspaceId, () -> jdbc.sql(statement).update()))
                .hasStackTraceContaining("permission denied for table ledger_entry");
    }
}
