package de.kalypzo.pantheon.core.backend.agora;

import de.kalypzo.agora.proto.v1.AuditEntry;
import de.kalypzo.agora.proto.v1.Condition;
import de.kalypzo.agora.proto.v1.Sort;
import de.kalypzo.agora.proto.v1.SoundSpec;
import de.kalypzo.agora.proto.v1.StoredAuditEntry;
import de.kalypzo.agora.proto.v1.TimelineRequest;
import de.kalypzo.pantheon.core.audit.AuditBundle;
import de.kalypzo.pantheon.core.audit.AuditRecord;
import de.kalypzo.pantheon.core.audit.StoredAuditRecord;
import de.kalypzo.pantheon.core.audit.TimelineSpec;
import de.kalypzo.pantheon.core.audit.Viewer;
import de.kalypzo.pantheon.core.backend.Delivery;
import de.kalypzo.pantheon.core.backend.DeliveryKind;
import de.kalypzo.pantheon.core.backend.PresenceEntry;
import de.kalypzo.pantheon.core.data.wire.DocChanged;
import de.kalypzo.pantheon.core.data.wire.DocSnapshot;
import de.kalypzo.pantheon.core.data.wire.QuerySpec;
import de.kalypzo.pantheon.core.data.wire.QueryTarget;
import de.kalypzo.pantheon.core.data.wire.SortSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.title.Title;

/** Agora-side (server direction) mappers: only tests play the Agora role, so production code does not carry them. */
final class ProtoMapperReverse {

    private static final GsonComponentSerializer GSON = GsonComponentSerializer.gson();

    private ProtoMapperReverse() {}

    static SortSpec fromProto(Sort s) {
        return new SortSpec(ProtoMapper.fromProto(s.getField()), s.getDescending());
    }

    static QueryTarget fromProto(de.kalypzo.agora.proto.v1.QueryTarget t) {
        return switch (t.getTargetCase()) {
            case PLAYERS -> new QueryTarget.Players();
            case STORE -> new QueryTarget.StoreTarget(ProtoMapper.storeRef(t.getStore()));
            case TARGET_NOT_SET -> throw new IllegalArgumentException("QueryTarget without target");
        };
    }

    static QuerySpec fromProto(de.kalypzo.agora.proto.v1.QuerySpec q) {
        return new QuerySpec(q.getWhereList().stream().map(ProtoMapper::fromProto).toList(),
                q.getSortList().stream().map(ProtoMapperReverse::fromProto).toList(), q.getLimit(), q.getOffset());
    }

    static de.kalypzo.agora.proto.v1.DocSnapshot toProto(DocSnapshot s) {
        var b = de.kalypzo.agora.proto.v1.DocSnapshot.newBuilder().setDoc(ProtoMapper.toProto(s.doc()));
        s.rows().forEach(r -> b.addRows(ProtoMapper.toProto(r)));
        return b.build();
    }

    static de.kalypzo.agora.proto.v1.DocChanged toProto(DocChanged c) {
        var b = de.kalypzo.agora.proto.v1.DocChanged.newBuilder().setRef(ProtoMapper.toProto(c.ref())).setVersion(c.version())
                .setDeleted(c.deleted()).putAllData(ProtoMapper.toProtoFields(c.data()));
        if (c.idempotencyKey() != null) {
            b.setIdempotencyKey(c.idempotencyKey());
        }
        return b.build();
    }

    static de.kalypzo.agora.proto.v1.PresenceEntry toProto(PresenceEntry e) {
        return de.kalypzo.agora.proto.v1.PresenceEntry.newBuilder().setPlayer(e.player().toString())
                .setName(e.name()).setServer(e.server() == null ? "" : e.server()).setProxy(e.proxy())
                .setLocale(e.locale().toLanguageTag()).setOnlineSinceMillis(e.onlineSince().toEpochMilli()).build();
    }

    static Delivery fromProto(de.kalypzo.agora.proto.v1.Delivery d) {
        var kind = d.getKind();
        if (kind == de.kalypzo.agora.proto.v1.DeliveryKind.DELIVERY_KIND_UNSPECIFIED
                || kind == de.kalypzo.agora.proto.v1.DeliveryKind.UNRECOGNIZED) {
            throw new IllegalArgumentException("Unknown delivery kind: " + kind);
        }
        Component content = d.getComponentJson().isEmpty() ? null : GSON.deserialize(d.getComponentJson());
        Component subtitle = d.getSubtitleJson().isEmpty() ? null : GSON.deserialize(d.getSubtitleJson());
        Title.Times times = d.hasTimes()
                ? Title.Times.times(Duration.ofMillis(d.getTimes().getFadeInMillis()),
                        Duration.ofMillis(d.getTimes().getStayMillis()), Duration.ofMillis(d.getTimes().getFadeOutMillis()))
                : null;
        Sound sound = null;
        if (d.hasSound()) {
            SoundSpec s = d.getSound();
            Sound.Source source = Sound.Source.NAMES.value(s.getSource());
            sound = Sound.sound(Key.key(s.getKey()), source == null ? Sound.Source.MASTER : source, s.getVolume(),
                    s.getPitch());
        }
        return new Delivery(DeliveryKind.valueOf(kind.name()), content, subtitle, times, sound);
    }

    static AuditBundle fromProto(de.kalypzo.agora.proto.v1.AuditBundle bundle) {
        List<AuditRecord> entries = new ArrayList<>(bundle.getEntriesCount());
        for (AuditEntry e : bundle.getEntriesList()) {
            entries.add(ProtoMapper.fromProto(e));
        }
        return new AuditBundle(entries, bundle.getDropped());
    }

    static StoredAuditEntry toProto(StoredAuditRecord r) {
        return StoredAuditEntry.newBuilder().setEntry(ProtoMapper.toProto(r.record())).setServer(r.server()).build();
    }

    static TimelineSpec fromProto(TimelineRequest r) {
        Viewer viewer = r.hasViewer()
                ? new Viewer(r.getViewer().hasPlayer() ? ProtoMapper.fromBytes(r.getViewer().getPlayer()) : null,
                        r.getViewer().getName(), r.getViewer().getVia())
                : null;
        return new TimelineSpec(ProtoMapper.fromBytes(r.getPlayer()),
                r.getFromMillis() == 0 ? null : Instant.ofEpochMilli(r.getFromMillis()),
                r.getToMillis() == 0 ? null : Instant.ofEpochMilli(r.getToMillis()), r.getActionsList(), r.getLimit(),
                r.hasCursor() ? ProtoMapper.fromBytes(r.getCursor()) : null, r.hasTrace() ? ProtoMapper.fromBytes(r.getTrace()) : null, viewer);
    }
}
