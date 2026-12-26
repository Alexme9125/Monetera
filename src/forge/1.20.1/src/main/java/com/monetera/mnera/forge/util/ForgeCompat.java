package com.monetera.mnera.forge.util;

import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.item.CommTerminalItem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * Forge 1.20.1 platform shim isolating Minecraft 1.20.1 APIs from {@code src/forge/shared}.
 */
public final class ForgeCompat {

    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MneraIds.MOD_ID);

    /** Registered Monetera creative mode tab for Forge 1.20.1. */
    public static final RegistryObject<CreativeModeTab> MAIN_TAB = CREATIVE_TABS.register(
            "main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.mnera.main"))
                    .icon(() -> new ItemStack(MneraForgeRegistries.COIN_100.get()))
                    .displayItems((params, output) -> {
                        output.accept(MneraForgeRegistries.PRIMITIVE_MINT_MACHINE_ITEM.get());
                        output.accept(MneraForgeRegistries.MINT_MACHINE_ITEM.get());
                        output.accept(MneraForgeRegistries.ATM_MACHINE_ITEM.get());
                        output.accept(MneraForgeRegistries.COOPERATION_HUB_ITEM.get());
                        output.accept(MneraForgeRegistries.BEACON_ITEM.get());
                        output.accept(MneraForgeRegistries.MOVE_BEACON_ITEM.get());
                        output.accept(MneraForgeRegistries.COMM_TERMINAL.get());
                        ItemStack chargedTerminal = new ItemStack(MneraForgeRegistries.COMM_TERMINAL.get());
                        CommTerminalItem.setStoredFe(chargedTerminal, 20_000);
                        output.accept(chargedTerminal);
                        output.accept(MneraForgeRegistries.COIN_1.get());
                        output.accept(MneraForgeRegistries.COIN_5.get());
                        output.accept(MneraForgeRegistries.COIN_10.get());
                        output.accept(MneraForgeRegistries.COIN_20.get());
                        output.accept(MneraForgeRegistries.COIN_50.get());
                        output.accept(MneraForgeRegistries.COIN_100.get());
                        output.accept(MneraForgeRegistries.COIN_200.get());
                        output.accept(MneraForgeRegistries.COIN_500.get());
                        output.accept(MneraForgeRegistries.COIN_1000.get());
                    })
                    .build()
    );

    private ForgeCompat() {
    }

    /** Returns the Minecraft version label for startup logs. */
    public static String mcVersionLabel() {
        return "1.20.1";
    }

    /** Returns the {@link Level} of an {@link Entity}. */
    public static Level level(Entity entity) {
        return entity.level();
    }

    /** Returns the {@link ServerLevel} of a {@link ServerPlayer}. */
    public static ServerLevel serverLevel(ServerPlayer player) {
        return player.serverLevel();
    }

    /** Creates metal block properties for Minecraft 1.20.1. */
    public static BlockBehaviour.Properties metalBlockProperties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL);
    }

    /** Creates stone block properties for Minecraft 1.20.1. */
    public static BlockBehaviour.Properties stoneBlockProperties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.STONE);
    }

    /** Returns whether {@code state} is a solid motion-blocking foundation block. */
    @SuppressWarnings("deprecation")
    public static boolean isSolidBlocking(BlockState state) {
        return state.isSolid() && state.blocksMotion();
    }

    /** Returns whether {@code state} is water. */
    public static boolean isWater(BlockState state) {
        return state.is(Blocks.WATER) || state.getFluidState().is(FluidTags.WATER);
    }

    /** Returns whether {@code state} is a replaceable natural plant (excluding fluids). */
    public static boolean isReplaceablePlant(BlockState state) {
        return state.getFluidState().isEmpty()
                && (state.is(BlockTags.REPLACEABLE_BY_TREES) || state.canBeReplaced());
    }

    /** Builds a dimension {@link ResourceKey} for {@code rl}. */
    public static ResourceKey<Level> dimensionKey(ResourceLocation rl) {
        return ResourceKey.create(Registries.DIMENSION, rl);
    }

    /** Builds an item {@link TagKey} for {@code rl}. */
    public static TagKey<Item> itemTagKey(ResourceLocation rl) {
        return TagKey.create(Registries.ITEM, rl);
    }

    /** Sends a command success message on {@link CommandSourceStack}. */
    public static void sendSuccess(CommandSourceStack src, Component message, boolean allowLogging) {
        src.sendSuccess(() -> message, allowLogging);
    }

    /** Returns the UI button click sound event. */
    public static SoundEvent uiButtonClickSound() {
        return SoundEvents.UI_BUTTON_CLICK.value();
    }

    /** Creates default {@link Item.Properties} (1.20.1 attaches items via {@link CreativeModeTab}). */
    public static Item.Properties itemProperties() {
        return new Item.Properties();
    }

    /** Registers Monetera's {@link CreativeModeTab} on the Forge mod event bus. */
    public static void registerCreativeTab(IEventBus modBus) {
        CREATIVE_TABS.register(modBus);
    }

    /** Limits sandstone road conversion to the original desert village structure. */
    public static boolean isDesertVillage(ServerLevel level, Structure structure) {
        var id = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE).getKey(structure);
        return id != null && "minecraft:village_desert".equals(id.toString());
    }

    /** Only built-in village starts can attest to a naturally generated house. */
    public static com.monetera.mnera.village.RelocationService.Houses villageHouses(ServerLevel level) {
        return new com.monetera.mnera.village.RelocationService.Houses(
                structure -> {
                    var id = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE).getKey(structure);
                    return id != null && id.toString().startsWith("minecraft:village_");
                },
                name -> level.getStructureManager().get(ResourceLocation.tryParse(name)),
                info -> info.pos());
    }
}
