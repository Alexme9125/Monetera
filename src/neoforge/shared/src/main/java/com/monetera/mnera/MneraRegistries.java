package com.monetera.mnera;

import com.mojang.serialization.Codec;
import com.monetera.mnera.block.AtmMachineBlock;
import com.monetera.mnera.block.CooperationHubBlock;
import com.monetera.mnera.block.MintMachineBlock;
import com.monetera.mnera.block.PrimitiveMintMachineBlock;
import com.monetera.mnera.blockentity.AtmMachineBlockEntity;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.blockentity.MintMachineBlockEntity;
import com.monetera.mnera.blockentity.PrimitiveMintMachineBlockEntity;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.item.CoinItem;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.item.CooperationHubBlockItem;
import com.monetera.mnera.menu.AtmMachineMenu;
import com.monetera.mnera.menu.CommTerminalMenu;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.menu.MayorNegotiationMenu;
import com.monetera.mnera.menu.MintMachineMenu;
import com.monetera.mnera.menu.PrimitiveMintMachineMenu;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraTooltipBlockItem;
import com.monetera.mnera.village.BeaconMenu;
import com.monetera.mnera.village.SurveyPost;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.function.Supplier;

/**
 * Canonical NeoForge registries for all Mnera blocks, items, block entities, menus,
 * and the Monetera creative mode tab.
 */
public final class MneraRegistries {

    private static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, MneraConstants.MOD_ID);
    /** Electrical balance of a single communication terminal in FE. */
    public static final Supplier<DataComponentType<Long>> FE = COMPONENTS.register("fe",
            () -> DataComponentType.<Long>builder().persistent(Codec.LONG)
                    .networkSynchronized(ByteBufCodecs.VAR_LONG).build());

    private static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(MneraConstants.MOD_ID);
    private static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(MneraConstants.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MneraConstants.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, MneraConstants.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MneraConstants.MOD_ID);

    // --- Blocks (4) ---

    public static final DeferredBlock<PrimitiveMintMachineBlock> PRIMITIVE_MINT_MACHINE_BLOCK = MneraNative.registerBlock(
            BLOCKS,
            "primitive_mint_machine",
            PrimitiveMintMachineBlock::new,
            () -> Block.Properties.of()
                    .strength(3.0F, 6.0F)
                    .sound(SoundType.STONE)
                    .lightLevel(state -> state.getValue(PrimitiveMintMachineBlock.ACTIVE) ? 13 : 0)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<MintMachineBlock> MINT_MACHINE_BLOCK = MneraNative.registerBlock(
            BLOCKS,
            "mint_machine",
            MintMachineBlock::new,
            () -> Block.Properties.of()
                    .strength(3.5F, 8.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<AtmMachineBlock> ATM_MACHINE_BLOCK = MneraNative.registerBlock(
            BLOCKS,
            "atm_machine",
            AtmMachineBlock::new,
            () -> Block.Properties.of()
                    .strength(3.5F, 8.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<CooperationHubBlock> COOPERATION_HUB_BLOCK = MneraNative.registerBlock(
            BLOCKS,
            "cooperation_hub",
            CooperationHubBlock::new,
            () -> Block.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.METAL)
                    .noLootTable()
    );

    public static final DeferredBlock<SurveyPost> BEACON = MneraNative.registerBlock(
            BLOCKS, "construction_beacon", SurveyPost::new,
            () -> Block.Properties.of().strength(2.5F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 10));

    public static final DeferredBlock<SurveyPost> MOVE_BEACON =
            MneraNative.registerBlock(
                    BLOCKS,
                    "relocation_beacon",
                    SurveyPost::new,
                    () ->
                            Block.Properties.of()
                                    .strength(2.5F)
                                    .sound(SoundType.METAL)
                                    .noOcclusion()
                                    .lightLevel(s -> 12));

    public static final DeferredItem<MneraTooltipBlockItem> BEACON_ITEM = MneraNative.registerCustomBlockItem(
            ITEMS, "construction_beacon", props -> new MneraTooltipBlockItem(
                    BEACON.get(),props,List.of("gui.mnera.land.hint")),Item.Properties::new);

    public static final DeferredItem<MneraTooltipBlockItem> MOVE_BEACON_ITEM =
            MneraNative.registerCustomBlockItem(
                    ITEMS,
                    "relocation_beacon",
                    props ->
                            new MneraTooltipBlockItem(
                                    MOVE_BEACON.get(), props, List.of("gui.mnera.move.hint")),
                    Item.Properties::new);

    public static final DeferredItem<MneraTooltipBlockItem> PRIMITIVE_MINT_MACHINE_ITEM = MneraNative.registerCustomBlockItem(
            ITEMS,
            "primitive_mint_machine",
            props -> new MneraTooltipBlockItem(
                    PRIMITIVE_MINT_MACHINE_BLOCK.get(),
                    props,
                    List.of()
            ),
            Item.Properties::new
    );

    public static final DeferredItem<MneraTooltipBlockItem> MINT_MACHINE_ITEM = MneraNative.registerCustomBlockItem(
            ITEMS,
            "mint_machine",
            props -> new MneraTooltipBlockItem(
                    MINT_MACHINE_BLOCK.get(),
                    props,
                    List.of("tooltip.mnera.electrical.lv")
            ),
            Item.Properties::new
    );

    public static final DeferredItem<MneraTooltipBlockItem> ATM_MACHINE_ITEM = MneraNative.registerCustomBlockItem(
            ITEMS,
            "atm_machine",
            props -> new MneraTooltipBlockItem(
                    ATM_MACHINE_BLOCK.get(),
                    props,
                    List.of("tooltip.mnera.electrical.lv")
            ),
            Item.Properties::new
    );

    public static final DeferredItem<CooperationHubBlockItem> COOPERATION_HUB_ITEM = MneraNative.registerCustomBlockItem(
            ITEMS,
            "cooperation_hub",
            props -> new CooperationHubBlockItem(COOPERATION_HUB_BLOCK.get(), props),
            Item.Properties::new
    );

    // --- Coins (9) ---

    public static final DeferredItem<Item> BANK_BLANK = MneraNative.registerItem(ITEMS, "bank_blank", Item::new, () -> new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> MINT_CASE = MneraNative.registerItem(ITEMS, "mint_case", Item::new, () -> new Item.Properties().stacksTo(1));

    public static final DeferredItem<CoinItem> COIN_1 = registerCoin(CurrencyDenomination.X1);
    public static final DeferredItem<CoinItem> COIN_5 = registerCoin(CurrencyDenomination.X5);
    public static final DeferredItem<CoinItem> COIN_10 = registerCoin(CurrencyDenomination.X10);
    public static final DeferredItem<CoinItem> COIN_20 = registerCoin(CurrencyDenomination.X20);
    public static final DeferredItem<CoinItem> COIN_50 = registerCoin(CurrencyDenomination.X50);
    public static final DeferredItem<CoinItem> COIN_100 = registerCoin(CurrencyDenomination.X100);
    public static final DeferredItem<CoinItem> COIN_200 = registerCoin(CurrencyDenomination.X200);
    public static final DeferredItem<CoinItem> COIN_500 = registerCoin(CurrencyDenomination.X500);
    public static final DeferredItem<CoinItem> COIN_1000 = registerCoin(CurrencyDenomination.X1000);

    // --- Electric Handheld (1) ---

    public static final DeferredItem<CommTerminalItem> COMM_TERMINAL_ITEM = MneraNative.registerItem(
            ITEMS,
            "comm_terminal",
            CommTerminalItem::new,
            Item.Properties::new
    );

    // --- Block Entities (4) ---

    public static final Supplier<BlockEntityType<PrimitiveMintMachineBlockEntity>> PRIMITIVE_MINT_MACHINE_BE =
            BLOCK_ENTITIES.register(
                    "primitive_mint_machine",
                    () -> MneraNative.createBlockEntityType(
                            PrimitiveMintMachineBlockEntity::new,
                            PRIMITIVE_MINT_MACHINE_BLOCK.get()
                    )
            );

    public static final Supplier<BlockEntityType<MintMachineBlockEntity>> MINT_MACHINE_BE =
            BLOCK_ENTITIES.register(
                    "mint_machine",
                    () -> MneraNative.createBlockEntityType(MintMachineBlockEntity::new, MINT_MACHINE_BLOCK.get())
            );

    public static final Supplier<BlockEntityType<AtmMachineBlockEntity>> ATM_MACHINE_BE =
            BLOCK_ENTITIES.register(
                    "atm_machine",
                    () -> MneraNative.createBlockEntityType(AtmMachineBlockEntity::new, ATM_MACHINE_BLOCK.get())
            );

    public static final Supplier<BlockEntityType<CooperationHubBlockEntity>> COOPERATION_HUB_BE =
            BLOCK_ENTITIES.register(
                    "cooperation_hub",
                    () -> MneraNative.createBlockEntityType(CooperationHubBlockEntity::new, COOPERATION_HUB_BLOCK.get())
            );

    public static final Supplier<MenuType<BeaconMenu>> BEACON_MENU =
            MENUS.register("construction_beacon", () -> IMenuTypeExtension.create(
                    (id, inv, buf) -> new BeaconMenu(MneraRegistries.BEACON_MENU.get(),
                            id,null,buf.readBlockPos(), BEACON.get())));

    public static final Supplier<MenuType<PrimitiveMintMachineMenu>> PRIMITIVE_MINT_MACHINE_MENU =
            MENUS.register("primitive_mint_machine", () -> IMenuTypeExtension.create(PrimitiveMintMachineMenu::new));

    public static final Supplier<MenuType<MintMachineMenu>> MINT_MACHINE_MENU =
            MENUS.register("mint_machine", () -> IMenuTypeExtension.create(MintMachineMenu::new));

    public static final Supplier<MenuType<AtmMachineMenu>> ATM_MACHINE_MENU =
            MENUS.register("atm_machine", () -> IMenuTypeExtension.create(AtmMachineMenu::new));

    public static final Supplier<MenuType<CooperationHubMenu>> COOPERATION_HUB_MENU =
            MENUS.register("cooperation_hub", () -> IMenuTypeExtension.create(CooperationHubMenu::new));

    public static final Supplier<MenuType<CommTerminalMenu>> COMM_TERMINAL_MENU =
            MENUS.register("comm_terminal", () -> IMenuTypeExtension.create(CommTerminalMenu::new));

    public static final Supplier<MenuType<MayorNegotiationMenu>> MAYOR_NEGOTIATION_MENU =
            MENUS.register("mayor_negotiation", () -> IMenuTypeExtension.create(MayorNegotiationMenu::new));

    // --- Creative Tab (1) ---

    public static final Supplier<CreativeModeTab> MAIN_TAB = TABS.register(
            "main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.mnera.main"))
                    .icon(() -> new ItemStack(COIN_100.get()))
                    .displayItems((params, output) -> {
                        output.accept(PRIMITIVE_MINT_MACHINE_ITEM.get());
                        output.accept(MINT_MACHINE_ITEM.get());
                        output.accept(ATM_MACHINE_ITEM.get());
                        output.accept(COOPERATION_HUB_ITEM.get());
                        output.accept(BEACON_ITEM.get());
                        output.accept(MOVE_BEACON_ITEM.get());
                        ItemStack chargedTerminal = new ItemStack(COMM_TERMINAL_ITEM.get());
                        CommTerminalItem.setEnergyFe(chargedTerminal, 20_000);
                        output.accept(COMM_TERMINAL_ITEM.get());
                        output.accept(chargedTerminal);
                        output.accept(COIN_1.get());
                        output.accept(COIN_5.get());
                        output.accept(COIN_10.get());
                        output.accept(COIN_20.get());
                        output.accept(COIN_50.get());
                        output.accept(COIN_100.get());
                        output.accept(COIN_200.get());
                        output.accept(COIN_500.get());
                        output.accept(COIN_1000.get());
                    })
                    .build()
    );

    private MneraRegistries() {
    }

    private static DeferredItem<CoinItem> registerCoin(CurrencyDenomination denomination) {
        return MneraNative.registerItem(
                ITEMS,
                denomination.itemPath(),
                props -> new CoinItem(props, denomination),
                Item.Properties::new
        );
    }

    /** Attaches all DeferredRegisters to the mod event bus. */
    public static void install(IEventBus modBus) {
        COMPONENTS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        MENUS.register(modBus);
        TABS.register(modBus);
    }
}
