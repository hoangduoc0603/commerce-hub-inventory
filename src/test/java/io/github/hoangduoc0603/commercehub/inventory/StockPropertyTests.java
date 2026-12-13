package io.github.hoangduoc0603.commercehub.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;

import io.github.hoangduoc0603.commercehub.inventory.InventoryDb.ReservationRow;
import io.github.hoangduoc0603.commercehub.inventory.InventoryDb.StockRow;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StaleOnHandException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

// Case 3, BR-29: property-based test kiểu "so với mô hình" (model-based).
//
// Mỗi seed sinh một chuỗi thao tác ngẫu nhiên (event nhu cầu mới, event cũ hoặc trùng, khai báo đúng, khai báo bằng số
// cũ, điều chỉnh) trên vài SKU và vài Order. Song song, một mô hình trong bộ nhớ (vài HashMap) tính kết quả đúng theo
// SRS. Sau MỖI thao tác, so DB với mô hình và kiểm các bất biến. Không cần biết trước ca lỗi nào: máy tự tìm.
//
// Đỏ thì thông báo lỗi ghi seed, bước và lịch sử thao tác. Tái hiện đúng ca đó:
//   ./gradlew test --tests StockPropertyTests -Dinventory.seed=<seed>
//
// Chạy tuần tự, một luồng: kiểm logic trạng thái đích. Tranh chấp do StockConcurrencyTests kiểm.
class StockPropertyTests extends InventoryTestSupport {

    private static final int SEEDS = 30;
    private static final int STEPS = 40;
    private static final int SKUS = 3;
    private static final int ORDERS = 4;
    private static final int LINES_PER_ORDER = 2;

    static LongStream seeds() {
        String only = System.getProperty("inventory.seed");
        return only != null ? LongStream.of(Long.parseLong(only)) : LongStream.rangeClosed(1, SEEDS);
    }

    // Mô hình của một Order: version đã áp và nhu cầu đích theo chỉ số dòng (chỉ dòng đã ghép, số lượng > 0).
    private static final class ModelOrder {
        final TestOrder order = new TestOrder();
        long appliedVersion;
        Map<Integer, Want> lines = Map.of();
    }

    // Mô hình của một SKU: chỉ cần On hand và đã khai báo hay chưa; reserved suy ra từ các Order.
    private static final class ModelSku {
        final UUID id = sku();
        int onHand;
        boolean declared;
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void BR29_randomOperationsKeepBalancesLedgerAndFlagsConsistent(long seed) {
        Random random = new Random(seed);
        List<ModelSku> skus = new ArrayList<>();
        for (int i = 0; i < SKUS; i++) {
            skus.add(new ModelSku());
        }
        List<ModelOrder> orders = new ArrayList<>();
        for (int i = 0; i < ORDERS; i++) {
            orders.add(new ModelOrder());
        }
        List<String> history = new ArrayList<>();

        for (int step = 1; step <= STEPS; step++) {
            int dice = random.nextInt(10);
            Set<UUID> oversoldNow = Set.of();
            ModelOrder touched = null;

            if (dice < 6) {
                // Event nhu cầu của một Order. 1/5 là bản cũ hoặc trùng (rebalance, retry): phải không đổi gì.
                ModelOrder model = orders.get(random.nextInt(ORDERS));
                boolean stale = model.appliedVersion > 0 && random.nextInt(5) == 0;
                long version = stale ? 1 + random.nextInt((int) model.appliedVersion) : model.appliedVersion + 1;
                Map<Integer, Want> lines = randomLines(random, skus);
                history.add("demand order#%d v%d %s%s".formatted(orders.indexOf(model), version, lines.values(),
                        stale ? " (stale)" : ""));
                apply(demand(model.order, version, lines.values().toArray(Want[]::new)));
                if (!stale) {
                    oversoldNow = skusIncreasedIntoShortage(model, lines, skus, orders);
                    model.appliedVersion = version;
                    model.lines = effective(lines);
                    touched = model;
                }
            } else if (dice < 8) {
                // "Đặt số tồn". 1/3 dùng số On hand đã cũ: phải ném StaleOnHandException và không đổi gì.
                ModelSku sku = skus.get(random.nextInt(SKUS));
                int target = random.nextInt(6);
                if (random.nextInt(3) == 0) {
                    history.add("setOnHand sku#%d expected %d (stale) -> %d".formatted(skus.indexOf(sku),
                            sku.onHand + 1, target));
                    assertThatThrownBy(() -> setOnHand(sku.id, sku.onHand + 1, target))
                            .as(context(seed, step, history))
                            .isInstanceOf(StaleOnHandException.class);
                } else {
                    history.add("setOnHand sku#%d %d -> %d".formatted(skus.indexOf(sku), sku.onHand, target));
                    setOnHand(sku.id, sku.onHand, target);
                    sku.onHand = target;
                    sku.declared = true;
                }
            } else {
                ModelSku sku = skus.get(random.nextInt(SKUS));
                int delta = random.nextInt(6) - 2;
                history.add("adjust sku#%d %+d".formatted(skus.indexOf(sku), delta));
                adjust(sku.id, delta);
                sku.onHand += delta;
                sku.declared = true;
            }

            checkProperties(context(seed, step, history), skus, orders, touched, oversoldNow);
        }
    }

    private void checkProperties(String context, List<ModelSku> skus, List<ModelOrder> orders,
                                 ModelOrder touched, Set<UUID> oversoldNow) {
        // P1. BR-29: số dư = tổng sổ cái, reserved = tổng Reservation mở. Hai cách kiểm độc lập phải cùng nói "khớp".
        assertThat(violations()).as(context).isEmpty();
        assertThat(db.mismatches(workspaceId)).as(context).isZero();

        // P2. Số dư từng SKU đúng như mô hình.
        for (ModelSku sku : skus) {
            int expectedReserved = orders.stream()
                    .flatMap(order -> order.lines.values().stream())
                    .filter(want -> sku.id.equals(want.sku()))
                    .mapToInt(Want::quantity)
                    .sum();
            StockRow row = db.stock(sku.id).orElse(new StockRow(0, 0, false));
            assertThat(row).as("%s%nsku#%d", context, skus.indexOf(sku))
                    .isEqualTo(new StockRow(sku.onHand, expectedReserved, sku.declared));
        }

        // P3. BR-20: Reservation mở của mỗi Order khớp nhu cầu đích của version đã áp.
        for (ModelOrder model : orders) {
            Set<ReservationRow> expected = new HashSet<>();
            for (Want want : model.lines.values()) {
                expected.add(new ReservationRow(model.order.lineId(want.index()), want.sku(), want.quantity(), "Open"));
            }
            assertThat(db.openReservations(model.order.id)).as("%s%norder#%d", context, orders.indexOf(model))
                    .containsExactlyInAnyOrderElementsOf(expected);
        }

        // P4. BR-19: không có cờ nằm lại. Order có cờ thì phải còn giữ ít nhất một SKU đã khai báo đang âm.
        for (ModelOrder model : orders) {
            if (db.isShort(model.order.id)) {
                boolean holdsShortSku = model.lines.values().stream()
                        .map(want -> db.stock(want.sku()).orElseThrow())
                        .anyMatch(row -> row.declared() && row.available() < 0);
                assertThat(holdsShortSku).as("%s%norder#%d is Short order but nothing it holds is short",
                        context, orders.indexOf(model)).isTrue();
            }
        }

        // P5. BR-19: Order vừa giữ thêm vào một SKU đã khai báo mà SKU đó âm thì phải có cờ, và có bút toán Oversell.
        if (touched != null && !oversoldNow.isEmpty()) {
            assertThat(db.isShort(touched.order.id)).as("%s%norder#%d oversold %s but has no flag",
                    context, orders.indexOf(touched), oversoldNow).isTrue();
            for (UUID sku : oversoldNow) {
                assertThat(db.oversells(sku)).as(context).isPositive();
            }
        }
    }

    // 0..2 dòng; mỗi dòng có thể chưa ghép (sku null) hoặc số lượng 0.
    private static Map<Integer, Want> randomLines(Random random, List<ModelSku> skus) {
        Map<Integer, Want> lines = new HashMap<>();
        for (int index = 0; index < LINES_PER_ORDER; index++) {
            if (random.nextInt(4) == 0) {
                continue;
            }
            UUID sku = random.nextInt(8) == 0 ? null : skus.get(random.nextInt(skus.size())).id;
            lines.put(index, want(index, sku, random.nextInt(4)));
        }
        return lines;
    }

    // SKU đã khai báo mà event này GIỮ THÊM trên đó và sau event Available âm. Mô hình chỉ cần trạng thái sau event: nhả
    // luôn chạy trước giữ, nên lần giữ cuối cùng trên SKU đó để lại đúng số Available sau event.
    private static Set<UUID> skusIncreasedIntoShortage(ModelOrder model, Map<Integer, Want> newLines,
                                                       List<ModelSku> skus, List<ModelOrder> orders) {
        Map<UUID, Integer> after = heldBySku(newLines);
        Set<UUID> result = new HashSet<>();
        for (ModelSku sku : skus) {
            boolean increased = increasedOnSomeLine(model.lines, newLines, sku.id);
            if (!sku.declared || !increased) {
                continue;
            }
            int reservedByOthers = orders.stream()
                    .filter(other -> other != model)
                    .flatMap(other -> other.lines.values().stream())
                    .filter(want -> sku.id.equals(want.sku()))
                    .mapToInt(Want::quantity)
                    .sum();
            int reservedAfter = reservedByOthers + after.getOrDefault(sku.id, 0);
            if (sku.onHand - reservedAfter < 0) {
                result.add(sku.id);
            }
        }
        return result;
    }

    // Có dòng nào mà phần giữ trên SKU này tăng (dòng mới, tăng số lượng, hoặc ghép từ SKU khác sang).
    private static boolean increasedOnSomeLine(Map<Integer, Want> oldLines, Map<Integer, Want> newLines, UUID sku) {
        for (Want want : newLines.values()) {
            if (!sku.equals(want.sku()) || want.quantity() == 0) {
                continue;
            }
            Want old = oldLines.get(want.index());
            int held = old != null && sku.equals(old.sku()) ? old.quantity() : 0;
            if (want.quantity() > held) {
                return true;
            }
        }
        return false;
    }

    // Chỉ các dòng thực sự cần giữ tồn: đã ghép và số lượng > 0.
    private static Map<Integer, Want> effective(Map<Integer, Want> lines) {
        Map<Integer, Want> result = new HashMap<>();
        lines.forEach((index, want) -> {
            if (want.sku() != null && want.quantity() > 0) {
                result.put(index, want);
            }
        });
        return Map.copyOf(result);
    }

    private static Map<UUID, Integer> heldBySku(Map<Integer, Want> lines) {
        Map<UUID, Integer> held = new HashMap<>();
        for (Want want : lines.values()) {
            if (want.sku() != null && want.quantity() > 0) {
                held.merge(want.sku(), want.quantity(), Integer::sum);
            }
        }
        return held;
    }

    private static String context(long seed, int step, List<String> history) {
        StringBuilder text = new StringBuilder("seed %d, step %d. History:".formatted(seed, step));
        for (int i = 0; i < history.size(); i++) {
            text.append("%n  %d. %s".formatted(i + 1, history.get(i)));
        }
        return text.toString();
    }
}
