package com.monetera.mnera.forge.util;

import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.item.CommTerminalItem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Material;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Forge 1.19.2 platform shim isolating Minecraft 1.19.2 APIs from {@code src/forge/shared}.
 */
public final class ForgeCompat {

    private ForgeCompat() {
    }

    /** Creative mode tab for Forge 1.19.2. */
    public static final CreativeModeTab CREATIVE_TAB = new CreativeModeTab(MneraIds.MOD_ID) {
        @Override
        public ItemStack makeIcon() {
            return new ItemStack(MneraForgeRegistries.COIN_100.get());
        }

        @Override
        public void fillItemList(NonNullList<ItemStack> items) {
            items.add(new ItemStack(MneraForgeRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get()));
            items.add(new ItemStack(MneraForgeRegistries.MINT_MACHINE_ITEM.get()));
            items.add(new ItemStack(MneraForgeRegistries.ATM_MACHINE_ITEM.get()));
            items.add(new ItemStack(MneraForgeRegistries.COOPERATION_HUB_ITEM.get()));
            items.add(new ItemStack(MneraForgeRegistries.BEACON_ITEM.get()));
            items.add(new ItemStack(MneraForgeRegistries.MOVE_BEACON_ITEM.get()));
            items.add(new ItemStack(MneraForgeRegistries.COMM_TERMINAL.get()));
            ItemStack chargedTerminal = new ItemStack(MneraForgeRegistries.COMM_TERMINAL.get());
            CommTerminalItem.setStoredFe(chargedTerminal, 20_000);
            items.add(chargedTerminal);
            items.add(new ItemStack(MneraForgeRegistries.COIN_1.get()));
            items.add(new ItemStack(MneraForgeRegistries.COIN_5.get()));
            items.add(new ItemStack(MneraForgeRegistries.COIN_10.get()));
            items.add(new ItemStack(MneraForgeRegistries.COIN_20.get()));
            items.add(new ItemStack(MneraForgeRegistries.COIN_50.get()));
            items.add(new ItemStack(MneraForgeRegistries.COIN_100.get()));
            items.add(new ItemStack(MneraForgeRegistries.COIN_200.get()));
            items.add(new ItemStack(MneraForgeRegistries.COIN_500.get()));
            items.add(new ItemStack(MneraForgeRegistries.COIN_1000.get()));
        }
    };

    /** Returns the Minecraft version label for startup logs. */
    public static String mcVersionLabel() {
        return "1.19.2";
    }

    /** Returns the {@link Level} of an {@link Entity}. */
    public static Level level(Entity entity) {
        return entity.level;
    }

    /** Returns the {@link ServerLevel} of a {@link ServerPlayer}. */
    public static ServerLevel serverLevel(ServerPlayer player) {
        return player.getLevel();
    }

    /** Creates metal block properties matching 1.19.2 {@link Material#METAL}. */
    public static BlockBehaviour.Properties metalBlockProperties() {
        return BlockBehaviour.Properties.of(Material.METAL);
    }

    /** Creates stone block properties matching 1.19.2 {@link Material#STONE}. */
    public static BlockBehaviour.Properties stoneBlockProperties() {
        return BlockBehaviour.Properties.of(Material.STONE);
    }

    /** Returns whether {@code state} is a solid motion-blocking foundation block. */
    public static boolean isSolidBlocking(BlockState state) {
        Material mat = state.getMaterial();
        return mat.isSolid() && mat.blocksMotion();
    }

    /** Returns whether {@code state} is water. */
    public static boolean isWater(BlockState state) {
        return state.is(Blocks.WATER) || state.getMaterial() == Material.WATER;
    }

    /** Returns whether {@code state} is a replaceable natural plant. */
    public static boolean isReplaceablePlant(BlockState state) {
        return state.is(BlockTags.REPLACEABLE_PLANTS);
    }

    /** Builds a dimension {@link ResourceKey} for {@code rl}. */
    public static ResourceKey<Level> dimensionKey(ResourceLocation rl) {
        return ResourceKey.create(Registry.DIMENSION_REGISTRY, rl);
    }

    /** Builds an item {@link TagKey} for {@code rl}. */
    public static TagKey<Item> itemTagKey(ResourceLocation rl) {
        return TagKey.create(Registry.ITEM_REGISTRY, rl);
    }

    /** Sends a command success message on {@link CommandSourceStack}. */
    public static void sendSuccess(CommandSourceStack src, Component message, boolean allowLogging) {
        src.sendSuccess(message, allowLogging);
    }

    /** Returns the UI button click sound event. */
    public static SoundEvent uiButtonClickSound() {
        return SoundEvents.UI_BUTTON_CLICK;
    }

    /** Creates default {@link Item.Properties} attached to Monetera's creative tab. */
    public static Item.Properties itemProperties() {
        return new Item.Properties().tab(CREATIVE_TAB);
    }

    /** Registers creative tabs on the mod event bus (no-op on 1.19.2). */
    public static void registerCreativeTab(IEventBus modBus) {
        // 1.19.2 CreativeModeTab registers itself on construction.
    }

    /** Limits sandstone road conversion to the original desert village structure. */
    public static boolean isDesertVillage(ServerLevel level, Structure structure) {
        var id = level.registryAccess().registryOrThrow(Registry.STRUCTURE_REGISTRY).getKey(structure);
        return id != null && "minecraft:village_desert".equals(id.toString());
    }

    /** Only built-in village starts can attest to a naturally generated house. */
    public static com.monetera.mnera.village.RelocationService.Houses villageHouses(ServerLevel level) {
        return new com.monetera.mnera.village.RelocationService.Houses(
                structure -> {
                    var id = level.registryAccess().registryOrThrow(Registry.STRUCTURE_REGISTRY).getKey(structure);
                    return id != null && id.toString().startsWith("minecraft:village_");
                },
                name -> level.getStructureManager().get(ResourceLocation.tryParse(name)),
                info -> info.pos);
    }
}
