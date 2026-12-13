package comp;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.block.FarmlandBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.ChickenEntity;
import net.minecraft.entity.passive.CowEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.passive.RabbitEntity;
import net.minecraft.entity.passive.SheepEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

public class CompanionEntity extends PathAwareEntity {
    private final SimpleInventory inventory = new SimpleInventory(36);
    private final Set<BlockPos> unreachable = new HashSet<>();
    private UUID owner;
    private int number = 1;
    private Task task = Task.FOLLOW;

    private BlockPos target;      // блок, к которому идём
    private int targetTicks;
    private BlockPos breaking;    // блок, который ломаем
    private int breakTicks;
    private int cooldown;
    private Direction mineDir = Direction.NORTH;
    private int mineStartY;

    public CompanionEntity(EntityType<? extends PathAwareEntity> type, World world) {
        super(type, world);
        setPersistent();
    }

    public static DefaultAttributeContainer.Builder attributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 40)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.3)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 6)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 48);
    }

    @Override
    protected void initGoals() {
        goalSelector.add(0, new SwimGoal(this));
    }

    @Override
    public void tickMovement() {
        tickHandSwing(); // анимация взмаха руки
        super.tickMovement();
    }

    void init(PlayerEntity player, int n) {
        owner = player.getUuid();
        number = n;
        setCustomName(Text.literal("Компаньон " + n));
        setCustomNameVisible(true);
    }

    boolean isOwner(PlayerEntity p) { return p.getUuid().equals(owner); }

    int number() { return number; }

    void setTask(Task t, ServerPlayerEntity player) {
        stopBreaking();
        task = t;
        target = null;
        unreachable.clear();
        getNavigation().stop();
        if (t == Task.MINE) {
            mineDir = player.getHorizontalFacing();
            mineStartY = getBlockY();
        }
        if (t == Task.FOLLOW && getWorld() == player.getWorld())
            requestTeleport(player.getX(), player.getY(), player.getZ());
        player.sendMessage(Text.literal("Компаньон " + number + ": " + t.title));
    }

    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (hand != Hand.MAIN_HAND || !isOwner(player)) return ActionResult.PASS;
        if (player instanceof ServerPlayerEntity sp)
            ServerPlayNetworking.send(sp, new Payloads.OpenMenu(getId()));
        return ActionResult.SUCCESS;
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        if (source.getAttacker() instanceof PlayerEntity p && isOwner(p)) return false;
        return super.damage(source, amount);
    }

    // ---------- инвентарь ----------

    private void store(ItemStack stack) {
        ItemStack rest = inventory.addStack(stack);
        if (!rest.isEmpty()) dropStack(rest);
    }

    void dropAll() {
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.removeStack(i);
            if (!s.isEmpty()) dropStack(s);
        }
    }

    void giveItems(ServerPlayerEntity player) {
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.removeStack(i);
            if (s.isEmpty()) continue;
            player.getInventory().insertStack(s);
            if (!s.isEmpty()) player.dropItem(s, false);
        }
        player.sendMessage(Text.literal("Компаньон " + number + " отдал вещи"));
    }

    @Override
    public void onDeath(DamageSource source) {
        if (!getWorld().isClient) dropAll();
        super.onDeath(source);
    }

    // ---------- мозг ----------

    @Override
    protected void mobTick() {
        super.mobTick();
        ServerWorld world = (ServerWorld) getWorld();
        ServerPlayerEntity player = owner == null ? null : world.getServer().getPlayerManager().getPlayer(owner);
        if (player == null || player.getWorld() != world) return;

        if (age % 40 == 0) heal(1);
        if (cooldown > 0) cooldown--;
        if (fight(world, player)) {
            stopBreaking();
            return;
        }
        switch (task) {
            case FOLLOW -> follow(player, 3);
            case GUARD -> follow(player, 5);
            case STAY -> getNavigation().stop();
            case WOOD -> wood(world);
            case MINE -> mine(world);
            case FOOD -> hunt(world);
            case FARM -> farm(world);
        }
    }

    private void follow(PlayerEntity player, double distance) {
        setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        double d = squaredDistanceTo(player);
        if (d > 24 * 24 && player.isOnGround()) requestTeleport(player.getX(), player.getY(), player.getZ());
        else if (d > distance * distance) getNavigation().startMovingTo(player, 1.2);
        else getNavigation().stop();
    }

    private boolean fight(ServerWorld world, PlayerEntity player) {
        LivingEntity center = task == Task.GUARD ? player : this;
        double radius = task == Task.GUARD ? 12 : 5;
        List<HostileEntity> enemies = world.getEntitiesByClass(HostileEntity.class,
                center.getBoundingBox().expand(radius),
                e -> e.isAlive() && !(e instanceof CreeperEntity)
                        && (!(e instanceof EndermanEntity) || e.getTarget() != null)
                        && canSee(e));
        LivingEntity enemy = enemies.stream()
                .min(Comparator.comparingDouble(this::squaredDistanceTo)).orElse(null);
        if (enemy == null) return false;
        melee(enemy);
        return true;
    }

    private void melee(LivingEntity enemy) {
        setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        getLookControl().lookAt(enemy);
        if (squaredDistanceTo(enemy) > 6) {
            getNavigation().startMovingTo(enemy, 1.3);
        } else if (cooldown == 0) {
            swingHand(Hand.MAIN_HAND);
            tryAttack(enemy);
            cooldown = 15;
        }
    }

    // ---------- блоки ----------

    private BlockPos search(int radius, int height, Predicate<BlockPos> wanted) {
        return BlockPos.findClosest(getBlockPos(), radius, height,
                p -> !unreachable.contains(p) && wanted.test(p)).map(BlockPos::toImmutable).orElse(null);
    }

    /** Идёт к цели. true, когда до блока можно дотянуться. */
    private boolean reach(BlockPos pos) {
        double dx = pos.getX() + 0.5 - getX();
        double dz = pos.getZ() + 0.5 - getZ();
        double dy = pos.getY() - getY();
        if (dx * dx + dz * dz <= 9 && dy >= -3 && dy <= 8) {
            getNavigation().stop();
            targetTicks = 0;
            return true;
        }
        if (targetTicks % 20 == 0)
            getNavigation().startMovingTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 1.1);
        if (++targetTicks > 200) {
            unreachable.add(pos);
            target = null;
            targetTicks = 0;
        }
        return false;
    }

    private void stopBreaking() {
        if (breaking != null) getWorld().setBlockBreakingInfo(getId(), breaking, -1);
        breaking = null;
        breakTicks = 0;
    }

    /** Ломает блок постепенно. true, когда блок сломан. */
    private boolean dig(ServerWorld world, BlockPos pos, ItemStack tool) {
        BlockState state = world.getBlockState(pos);
        if (state.isAir()) return true;
        float hardness = state.getHardness(world, pos);
        if (hardness < 0 || (state.isToolRequired() && !tool.isSuitableFor(state))) {
            unreachable.add(pos);
            target = null;
            return false;
        }
        if (!pos.equals(breaking)) {
            stopBreaking();
            breaking = pos;
        }
        setStackInHand(Hand.MAIN_HAND, tool);
        getLookControl().lookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (breakTicks % 6 == 0) swingHand(Hand.MAIN_HAND);
        int needed = Math.max(5, (int) (hardness * 8));
        world.setBlockBreakingInfo(getId(), pos, Math.min(9, ++breakTicks * 10 / needed));
        if (breakTicks < needed) return false;

        for (ItemStack drop : Block.getDroppedStacks(state, world, pos, world.getBlockEntity(pos), this, tool))
            store(drop);
        world.breakBlock(pos, false, this);
        stopBreaking();
        return true;
    }

    /** Только настоящие деревья: над бревном должна быть природная листва. Дома не трогаем. */
    private boolean isTree(ServerWorld world, BlockPos pos) {
        if (!world.getBlockState(pos).isIn(BlockTags.LOGS)) return false;
        BlockPos top = pos;
        for (int i = 0; i < 24 && world.getBlockState(top.up()).isIn(BlockTags.LOGS); i++) top = top.up();
        for (BlockPos p : BlockPos.iterate(top.add(-2, -1, -2), top.add(2, 2, 2))) {
            BlockState s = world.getBlockState(p);
            if (s.getBlock() instanceof LeavesBlock && !s.get(LeavesBlock.PERSISTENT)) return true;
        }
        return false;
    }

    private void wood(ServerWorld world) {
        if (target == null || !world.getBlockState(target).isIn(BlockTags.LOGS)) {
            if (age % 20 != 0) return;
            target = search(20, 6, p -> isTree(world, p));
            if (target == null) return;
        }
        if (reach(target) && dig(world, target, new ItemStack(Items.IRON_AXE))) {
            // выше по стволу
            target = world.getBlockState(target.up()).isIn(BlockTags.LOGS) ? target.up() : null;
        }
    }

    private static boolean isOre(BlockState s) {
        return s.isIn(BlockTags.COAL_ORES) || s.isIn(BlockTags.IRON_ORES) || s.isIn(BlockTags.COPPER_ORES)
                || s.isIn(BlockTags.GOLD_ORES) || s.isIn(BlockTags.DIAMOND_ORES)
                || s.isIn(BlockTags.REDSTONE_ORES) || s.isIn(BlockTags.LAPIS_ORES)
                || s.isIn(BlockTags.EMERALD_ORES);
    }

    private void mine(ServerWorld world) {
        ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        if (target != null && !isOre(world.getBlockState(target))) target = null;
        if (target == null && age % 10 == 0)
            target = search(4, 3, p -> isOre(world.getBlockState(p)) && safe(world, p));
        if (target != null) {
            getNavigation().stop();
            dig(world, target, pickaxe);
            return;
        }
        // Лестница вниз, потом ровный туннель
        boolean down = getBlockY() > Math.max(world.getBottomY() + 8, mineStartY - 50);
        BlockPos next = getBlockPos().offset(mineDir);
        if (down) next = next.down();
        BlockPos[] space = down ? new BlockPos[]{next.up(2), next.up(), next} : new BlockPos[]{next.up(), next};

        if (world.getBlockState(next.down()).getCollisionShape(world, next.down()).isEmpty()) {
            turn();
            return;
        }
        for (BlockPos p : space) {
            BlockState s = world.getBlockState(p);
            if (!safe(world, p) || world.getBlockEntity(p) != null || s.getHardness(world, p) < 0
                    || (s.isToolRequired() && !pickaxe.isSuitableFor(s))) {
                turn();
                return;
            }
            if (!s.getCollisionShape(world, p).isEmpty()) {
                dig(world, p, pickaxe);
                return;
            }
        }
        if (cooldown == 0) {
            requestTeleport(next.getX() + 0.5, next.getY(), next.getZ() + 0.5);
            cooldown = 10;
        }
    }

    private void turn() {
        stopBreaking();
        mineDir = mineDir.rotateYClockwise();
    }

    /** Рядом нет воды и лавы. */
    private boolean safe(ServerWorld world, BlockPos pos) {
        if (!world.getFluidState(pos).isEmpty()) return false;
        for (Direction d : Direction.values())
            if (!world.getFluidState(pos.offset(d)).isEmpty()) return false;
        return true;
    }

    private void hunt(ServerWorld world) {
        for (ItemEntity item : world.getEntitiesByClass(ItemEntity.class, getBoundingBox().expand(3), e -> e.isAlive())) {
            store(item.getStack().copy());
            item.discard();
        }
        AnimalEntity prey = world.getEntitiesByClass(AnimalEntity.class, getBoundingBox().expand(24, 8, 24),
                        a -> a.isAlive() && !a.isBaby() && !a.hasCustomName() && !a.isLeashed()
                                && (a instanceof CowEntity || a instanceof PigEntity || a instanceof SheepEntity
                                || a instanceof ChickenEntity || a instanceof RabbitEntity))
                .stream()
                // оставляем минимум двоих каждого вида на развод
                .filter(a -> world.getEntitiesByClass(a.getClass(), a.getBoundingBox().expand(24),
                        o -> o.isAlive() && !o.isBaby()).size() > 2)
                .min(Comparator.comparingDouble(this::squaredDistanceTo)).orElse(null);
        if (prey != null) melee(prey);
    }

    private static final Map<Item, Block> SEEDS = Map.of(
            Items.WHEAT_SEEDS, Blocks.WHEAT,
            Items.CARROT, Blocks.CARROTS,
            Items.POTATO, Blocks.POTATOES,
            Items.BEETROOT_SEEDS, Blocks.BEETROOTS);

    private int seedSlot() {
        for (int i = 0; i < inventory.size(); i++)
            if (SEEDS.containsKey(inventory.getStack(i).getItem())) return i;
        return -1;
    }

    private boolean ripe(ServerWorld world, BlockPos p) {
        BlockState s = world.getBlockState(p);
        return s.getBlock() instanceof CropBlock crop && crop.isMature(s);
    }

    private boolean emptyBed(ServerWorld world, BlockPos p) {
        return world.getBlockState(p).isAir() && world.getBlockState(p.down()).getBlock() instanceof FarmlandBlock;
    }

    private void farm(ServerWorld world) {
        if (target == null || !(ripe(world, target) || (emptyBed(world, target) && seedSlot() >= 0))) {
            if (age % 20 != 0) return;
            target = search(16, 3, p -> ripe(world, p) || (seedSlot() >= 0 && emptyBed(world, p)));
            if (target == null) return;
        }
        if (!reach(target) || cooldown > 0) return;
        swingHand(Hand.MAIN_HAND);
        BlockState state = world.getBlockState(target);
        if (state.getBlock() instanceof CropBlock crop) {
            for (ItemStack drop : Block.getDroppedStacks(state, world, target, null, this, ItemStack.EMPTY))
                store(drop);
            world.setBlockState(target, Blocks.AIR.getDefaultState());
            // сразу сажаем то же самое, тратя одно семя
            for (int i = 0; i < inventory.size(); i++) {
                Item item = inventory.getStack(i).getItem();
                if (SEEDS.get(item) == crop) {
                    inventory.removeStack(i, 1);
                    world.setBlockState(target, crop.getDefaultState());
                    break;
                }
            }
        } else {
            int slot = seedSlot();
            Item item = inventory.getStack(slot).getItem();
            inventory.removeStack(slot, 1);
            world.setBlockState(target, SEEDS.get(item).getDefaultState());
        }
        target = null;
        cooldown = 10;
    }

    // ---------- сохранение ----------

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        if (owner != null) nbt.putUuid("Owner", owner);
        nbt.putInt("Number", number);
        nbt.putString("Task", task.name());
        nbt.putInt("MineDir", mineDir.getHorizontal());
        nbt.putInt("MineStartY", mineStartY);
        nbt.put("Items", inventory.toNbtList(getRegistryManager()));
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.containsUuid("Owner")) owner = nbt.getUuid("Owner");
        number = nbt.getInt("Number");
        if (nbt.contains("Task")) task = Task.valueOf(nbt.getString("Task"));
        mineDir = Direction.fromHorizontal(nbt.getInt("MineDir"));
        mineStartY = nbt.getInt("MineStartY");
        inventory.readNbtList(nbt.getList("Items", NbtElement.COMPOUND_TYPE), getRegistryManager());
    }
}
