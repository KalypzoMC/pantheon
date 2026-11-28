package de.kalypzo.pantheon.core.data;

import static org.assertj.core.api.Assertions.assertThat;

import de.kalypzo.pantheon.core.data.wire.ApplyResult;
import de.kalypzo.pantheon.core.data.wire.FieldCondition;
import de.kalypzo.pantheon.core.data.wire.FieldOp;
import de.kalypzo.pantheon.core.data.wire.PlayerRow;
import de.kalypzo.pantheon.core.data.wire.Row;
import de.kalypzo.pantheon.data.DataNamespace;
import de.kalypzo.pantheon.data.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/** Rebase of later own ops onto the rows of an applied conditional request. */
class SnapshotDocTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Field<Long> COINS = DataNamespace.of("economy").ofLong("coins", 0L);

    private final List<CompletableFuture<ApplyResult>> requests = new ArrayList<>();
    private final SnapshotDoc doc = SnapshotDoc.of("p", new RemoteDocImpl.Target() {
        @Override
        public void write(List<FieldOp> ops) {
        }

        @Override
        public CompletableFuture<ApplyResult> writeConditional(List<FieldOp> ops, List<FieldCondition> conditions) {
            CompletableFuture<ApplyResult> f = new CompletableFuture<>();
            requests.add(f);
            return f;
        }
    }, List.of(new Row(new PlayerRow(PLAYER, "economy"), 1, Map.of("coins", 0L))));

    private static ApplyResult applied(long coins) {
        return new ApplyResult(true, List.of(new Row(new PlayerRow(PLAYER, "economy"), 2, Map.of("coins", coins))));
    }

    @Test
    void failedRebaseStillClosesLog() {
        CompletableFuture<Boolean> first = doc.withdraw(COINS, 5);
        doc.inc(COINS, 10); // does not fit on top of the applied rows below
        requests.get(0).complete(applied(Long.MAX_VALUE - 5));

        assertThat(first).isCompletedWithValue(true);

        // a later cycle must not replay the old inc(10): had the log stayed, it would overflow again
        CompletableFuture<Boolean> second = doc.withdraw(COINS, 1);
        requests.get(1).complete(applied(7));
        assertThat(second).isCompletedWithValue(true);
        assertThat(doc.get(COINS)).isEqualTo(7L);
    }
}
