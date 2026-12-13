package comp;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public final class Payloads {
    /** Сервер -> клиент: открыть меню. entityId = -1 значит выбор количества. */
    public record OpenMenu(int entityId) implements CustomPayload {
        public static final Id<OpenMenu> ID = new Id<>(Identifier.of("companions", "open"));
        public static final PacketCodec<RegistryByteBuf, OpenMenu> CODEC =
                PacketCodec.tuple(PacketCodecs.VAR_INT, OpenMenu::entityId, OpenMenu::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record Spawn(int count) implements CustomPayload {
        public static final Id<Spawn> ID = new Id<>(Identifier.of("companions", "spawn"));
        public static final PacketCodec<RegistryByteBuf, Spawn> CODEC =
                PacketCodec.tuple(PacketCodecs.VAR_INT, Spawn::count, Spawn::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** action: номер задачи, либо -1 = отдать вещи. */
    public record Order(int entityId, int action) implements CustomPayload {
        public static final Id<Order> ID = new Id<>(Identifier.of("companions", "order"));
        public static final PacketCodec<RegistryByteBuf, Order> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, Order::entityId,
                PacketCodecs.VAR_INT, Order::action,
                Order::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }
}
