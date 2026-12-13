package comp;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

public class CompanionsMod implements ModInitializer {
    public static final EntityType<CompanionEntity> COMPANION = Registry.register(
            Registries.ENTITY_TYPE, Identifier.of("companions", "companion"),
            EntityType.Builder.create(CompanionEntity::new, SpawnGroup.MISC)
                    .dimensions(0.6f, 1.8f).eyeHeight(1.62f).build("companion"));

    @Override
    public void onInitialize() {
        FabricDefaultAttributeRegistry.register(COMPANION, CompanionEntity.attributes());
        PayloadTypeRegistry.playS2C().register(Payloads.OpenMenu.ID, Payloads.OpenMenu.CODEC);
        PayloadTypeRegistry.playC2S().register(Payloads.Spawn.ID, Payloads.Spawn.CODEC);
        PayloadTypeRegistry.playC2S().register(Payloads.Order.ID, Payloads.Order.CODEC);
        Llm.load();

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                ServerPlayNetworking.send(handler.player, new Payloads.OpenMenu(-1)));

        ServerPlayNetworking.registerGlobalReceiver(Payloads.Spawn.ID, (payload, context) ->
                spawn(context.player(), Math.max(1, Math.min(4, payload.count()))));

        ServerPlayNetworking.registerGlobalReceiver(Payloads.Order.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            Entity e = player.getServerWorld().getEntityById(payload.entityId());
            if (!(e instanceof CompanionEntity c) || !c.isOwner(player)) return;
            if (payload.action() == -1) c.giveItems(player);
            else if (payload.action() >= 0 && payload.action() < Task.values().length)
                c.setTask(Task.values()[payload.action()], player);
        });

        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) ->
                onChat(sender, message.getContent().getString().toLowerCase().trim()));
    }

    static List<CompanionEntity> owned(MinecraftServer server, ServerPlayerEntity player) {
        List<CompanionEntity> list = new ArrayList<>();
        for (ServerWorld w : server.getWorlds())
            list.addAll(w.getEntitiesByType(COMPANION, c -> c.isOwner(player)));
        return list;
    }

    private static void spawn(ServerPlayerEntity player, int count) {
        ServerWorld world = player.getServerWorld();
        for (CompanionEntity old : owned(player.getServer(), player)) {
            old.dropAll();
            old.discard();
        }
        for (int i = 1; i <= count; i++) {
            CompanionEntity c = COMPANION.create(world);
            if (c == null) continue;
            c.refreshPositionAndAngles(player.getX(), player.getY(), player.getZ(), player.getYaw(), 0);
            c.init(player, i);
            world.spawnEntity(c);
        }
        player.sendMessage(Text.literal("Нажми ПКМ по компаньону или напиши в чат: «1 дерево», «все за мной», «2 отдай», «меню»"));
    }

    private static void onChat(ServerPlayerEntity player, String text) {
        if (text.equals("меню")) {
            ServerPlayNetworking.send(player, new Payloads.OpenMenu(-1));
            return;
        }
        String[] parts = text.split("[\\s,:]+", 2);
        if (parts.length < 2) return;
        boolean all = parts[0].equals("все");
        if (!all && !parts[0].matches("[1-4]")) return;

        for (CompanionEntity c : owned(player.getServer(), player)) {
            if (!all && c.number() != Integer.parseInt(parts[0])) continue;
            if (parts[1].contains("отдай")) {
                c.giveItems(player);
                continue;
            }
            Task task = Task.parse(parts[1]);
            if (task != null) c.setTask(task, player);
            else Llm.ask(player.getServer(), parts[1], t -> { if (c.isAlive()) c.setTask(t, player); },
                    () -> player.sendMessage(Text.literal("Не понял задачу: " + parts[1])));
        }
    }
}
