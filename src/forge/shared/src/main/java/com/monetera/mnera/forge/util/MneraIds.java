package com.monetera.mnera.forge.util;

import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.MintIngredient;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.SlotStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.tags.ITag;
import net.minecraftforge.registries.tags.ITagManager;

/**
 * Shared Forge 1.19.2 registry, tag, coordinate, NBT, currency, and block-state conversion helpers.
 */
public final class MneraIds {

    public static final String MOD_ID = "mnera";

    private MneraIds() {
    }

    /** Creates a {@code mnera:<path>} {@link ResourceLocation}. */
    @SuppressWarnings("removal")
    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }

    /** Safely parses an arbitrary {@link ResourceLocation}, returning {@code null} on malformed input. */
    @Nullable
    public static ResourceLocation parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return ResourceLocation.tryParse(raw.trim().toLowerCase(Locale.ROOT));
    }

    /** Returns the canonical registry ID of {@code stack}, or {@code ""} if empty. */
    public static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        return itemId(stack.getItem());
    }

    /** Returns the canonical registry ID of {@code item}, or {@code ""} if unregistered. */
    public static String itemId(@Nullable Item item) {
        if (item == null || item == Items.AIR) {
            return "";
        }
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
        return key == null ? "" : key.toString();
    }

    /** Returns the canonical registry ID of {@code block}, or {@code ""} if unregistered. */
    public static String blockId(@Nullable Block block) {
        if (block == null) {
            return "";
        }
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(block);
        return key == null ? "" : key.toString();
    }

    /** Checks whether an item ID is registered in Forge's live item registry. */
    public static boolean itemExists(@Nullable String itemId) {
        ResourceLocation rl = parse(itemId);
        if (rl == null || !ForgeRegistries.ITEMS.containsKey(rl)) {
            return false;
        }
        Item item = ForgeRegistries.ITEMS.getValue(rl);
        return item != null && item != Items.AIR;
    }

    /** Checks whether a block ID is registered in Forge's live block registry and is not air. */
    public static boolean blockExists(@Nullable String blockId) {
        ResourceLocation rl = parse(blockId);
        if (rl == null || !ForgeRegistries.BLOCKS.containsKey(rl)) {
            return false;
        }
        Block block = ForgeRegistries.BLOCKS.getValue(rl);
        return block != null && block != Blocks.AIR;
    }

    /** Creates an icon {@link ItemStack} for a block or item ID, falling back to {@link Block#asItem()}. */
    public static ItemStack createBlockOrItemIcon(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = createStack(id, 1, "", null);
        if (!stack.isEmpty()) {
            return stack;
        }
        ResourceLocation rl = parse(id);
        if (rl != null && ForgeRegistries.BLOCKS.containsKey(rl)) {
            Block block = ForgeRegistries.BLOCKS.getValue(rl);
            if (block != null && block != Blocks.AIR) {
                Item asItem = block.asItem();
                if (asItem != null && asItem != Items.AIR) {
                    return new ItemStack(asItem);
                }
            }
        }
        return ItemStack.EMPTY;
    }

    /** Resolves an {@link Item} by ID, returning {@code null} if missing or air. */
    @Nullable
    public static Item getItem(@Nullable String itemId) {
        ResourceLocation rl = parse(itemId);
        if (rl == null || !ForgeRegistries.ITEMS.containsKey(rl)) {
            return null;
        }
        Item item = ForgeRegistries.ITEMS.getValue(rl);
        return item == Items.AIR ? null : item;
    }

    /** Creates an {@link ItemStack} from an item ID, count, and optional enchantment spec or SNBT string. */
    public static ItemStack createStack(String itemId, int count, @Nullable String nbtJson, @Nullable String enchantSpec) {
        if (count <= 0) {
            return ItemStack.EMPTY;
        }
        if ("minecraft:enchanted_book".equalsIgnoreCase(itemId) && enchantSpec != null && !enchantSpec.isBlank()) {
            ItemStack book = createEnchantedBook(enchantSpec);
            if (!book.isEmpty()) {
                book.setCount(Math.min(count, book.getMaxStackSize()));
                return book;
            }
        }
        Item item = getItem(itemId);
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item, Math.min(count, item.getMaxStackSize()));
        if (nbtJson != null && !nbtJson.isBlank()) {
            try {
                CompoundTag tag = TagParser.parseTag(nbtJson);
                if (!tag.isEmpty()) {
                    stack.setTag(tag);
                }
            } catch (Exception ignored) {
                // Ignore malformed optional SNBT
            }
        }
        return stack;
    }

    /** Builds an {@link EnchantedBookItem} stack from specs like {@code "minecraft:mending:1"}. */
    public static ItemStack createEnchantedBook(String enchantSpec) {
        if (enchantSpec == null || enchantSpec.isBlank()) {
            return new ItemStack(Items.ENCHANTED_BOOK);
        }
        String trimmed = enchantSpec.trim();
        int lastColon = trimmed.lastIndexOf(':');
        String enchIdStr = trimmed;
        int level = 1;
        if (lastColon > 0) {
            String maybeNum = trimmed.substring(lastColon + 1);
            try {
                level = Math.max(1, Integer.parseInt(maybeNum));
                enchIdStr = trimmed.substring(0, lastColon);
            } catch (NumberFormatException ignored) {
                // Treat entire string as enchantment id at level 1
            }
        }
        ResourceLocation rl = parse(enchIdStr);
        if (rl != null && ForgeRegistries.ENCHANTMENTS.containsKey(rl)) {
            Enchantment ench = ForgeRegistries.ENCHANTMENTS.getValue(rl);
            if (ench != null) {
                return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(ench, level));
            }
        }
        return new ItemStack(Items.ENCHANTED_BOOK);
    }

    /** Returns the canonical SNBT string for an {@link ItemStack}'s tag, or {@code ""} if untagged. */
    public static String nbtJson(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) {
            return "";
        }
        CompoundTag tag = stack.getTag();
        return (tag == null || tag.isEmpty()) ? "" : tag.toString();
    }

    /** Converts a live Minecraft {@link ItemStack} to a pure-Java {@link SlotStack}. */
    @Nullable
    public static SlotStack toSlotStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String id = itemId(stack);
        if (id.isEmpty()) {
            return null;
        }
        return new SlotStack(id, stack.getCount(), nbtJson(stack));
    }

    /** Refuses filled vanilla containers, bundles and inventory-bearing mod items. */
    public static boolean hasTradeCargo(ItemStack stack) {
        CompoundTag data = stack.getTag();
        if (data != null && (!data.getList("Items", 10).isEmpty()
                || !data.getCompound("BlockEntityTag").getList("Items", 10).isEmpty()
                || !data.getList("ChargedProjectiles", 10).isEmpty())) return true;
        try {
            var contents = stack.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER)
                    .orElse(null);
            if (contents != null) for (int i = 0; i < contents.getSlots(); i++) {
                if (!contents.getStackInSlot(i).isEmpty()) return true;
            }
        } catch (RuntimeException | LinkageError inaccessible) {
            // An incompatible inventory provider must not turn cargo into a sellable empty container.
            return true;
        }
        return false;
    }

    /** A malformed warehouse tag must never be treated as a pristine delivery. */
    public static ItemStack deliveryStack(SlotStack slot) {
        if (slot == null || slot.count() <= 0) return ItemStack.EMPTY;
        if (slot.nbtJson().isBlank()) return fromSlotStack(slot);
        if (slot.nbtJson().startsWith("enchant:") && slot.matchesItem("minecraft:enchanted_book")) {
            return createEnchantedBook(slot.nbtJson().substring("enchant:".length()));
        }
        try {
            CompoundTag tag = TagParser.parseTag(slot.nbtJson());
            ItemStack stack = createStack(slot.itemId(), slot.count(), null, null);
            if (!stack.isEmpty() && !tag.isEmpty()) stack.setTag(tag);
            return stack;
        } catch (Exception invalidMetadata) {
            return ItemStack.EMPTY;
        }
    }

    /** Converts a pure-Java {@link SlotStack} back to a Minecraft {@link ItemStack}. */
    public static ItemStack fromSlotStack(@Nullable SlotStack slotStack) {
        if (slotStack == null || slotStack.count() <= 0) {
            return ItemStack.EMPTY;
        }
        return createStack(slotStack.itemId(), slotStack.count(), slotStack.nbtJson(), null);
    }

    /** Returns live item tag identifiers without a leading hash, including datapack tags. */
    public static Collection<String> itemTradeTags(String itemId) {
        Item item = getItem(itemId);
        return item == null ? List.of() : item.builtInRegistryHolder().tags()
                .map(tag -> tag.location().toString()).toList();
    }

    private static final Map<String, TagKey<Item>> ITEM_TAG_KEY_CACHE = new ConcurrentHashMap<>();

    /** Shared {@link MintIngredient.TagMatcher} querying Forge's live item tag manager for both {@code forge:} and {@code c:}. */
    public static final MintIngredient.TagMatcher ITEM_TAG_MATCHER = (itemId, tagId) -> {
        Item item = getItem(itemId);
        if (item == null) {
            return false;
        }
        return hasItemTag(item, tagId);
    };

    /** Checks whether {@code item} belongs to {@code tagId} (without leading {@code '#'}). */
    public static boolean hasItemTag(Item item, String tagId) {
        if (item == null || tagId == null || tagId.isBlank()) {
            return false;
        }
        ITagManager<Item> tagManager = ForgeRegistries.ITEMS.tags();
        if (tagManager == null) {
            return false;
        }
        String clean = (tagId.startsWith("#") ? tagId.substring(1) : tagId).trim().toLowerCase(Locale.ROOT);
        TagKey<Item> key = ITEM_TAG_KEY_CACHE.computeIfAbsent(clean, raw -> {
            ResourceLocation rl = parse(raw);
            return rl == null ? null : tagManager.createTagKey(rl);
        });
        return key != null && tagManager.getTag(key).contains(item);
    }

    /**
     * Resolves the first registered non-air item ID belonging to {@code tagSpec} (expanding
     * {@code forge:}/{@code c:} namespaces and Forge 1.19.2 &harr; NeoForge 1.21+ renames).
     */
    public static Optional<String> findFirstItemIdForTag(@Nullable String tagSpec) {
        if (tagSpec == null || tagSpec.isBlank()) {
            return Optional.empty();
        }
        ITagManager<Item> tagManager = ForgeRegistries.ITEMS.tags();
        if (tagManager == null) {
            return Optional.empty();
        }
        for (String candidate : CommonTagAliases.expandTagCandidates(tagSpec)) {
            TagKey<Item> key = ITEM_TAG_KEY_CACHE.computeIfAbsent(candidate, raw -> {
                ResourceLocation rl = parse(raw);
                return rl == null ? null : tagManager.createTagKey(rl);
            });
            if (key == null) {
                continue;
            }
            ITag<Item> tag = tagManager.getTag(key);
            if (!tag.isEmpty()) {
                for (Item item : tag) {
                    if (item != null && item != Items.AIR) {
                        String id = itemId(item);
                        if (!id.isEmpty()) {
                            return Optional.of(id);
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves ALL registered non-air item IDs belonging to {@code tagSpec} (expanding
     * {@code forge:}/{@code c:} namespaces and cross-version aliases) for Pass-3
     * {@link com.monetera.mnera.api.commerce.TagGoodsRegistry} batch expansion.
     */
    public static Collection<String> findAllItemIdsForTag(@Nullable String tagSpec) {
        if (tagSpec == null || tagSpec.isBlank()) {
            return List.of();
        }
        ITagManager<Item> tagManager = ForgeRegistries.ITEMS.tags();
        if (tagManager == null) {
            return List.of();
        }
        Set<String> found = new LinkedHashSet<>();
        for (String candidate : CommonTagAliases.expandTagCandidates(tagSpec)) {
            TagKey<Item> key = ITEM_TAG_KEY_CACHE.computeIfAbsent(candidate, raw -> {
                ResourceLocation rl = parse(raw);
                return rl == null ? null : tagManager.createTagKey(rl);
            });
            if (key == null) {
                continue;
            }
            ITag<Item> tag = tagManager.getTag(key);
            if (!tag.isEmpty()) {
                for (Item item : tag) {
                    if (item != null && item != Items.AIR) {
                        String id = itemId(item);
                        if (!id.isEmpty()) {
                            found.add(id);
                        }
                    }
                }
            }
        }
        return found;
    }

    /** Checks whether {@code stack} matches either an exact item ID or a {@code #tag} (supporting {@code forge:} & {@code c:}). */
    public static boolean matchesItemOrTag(ItemStack stack, String spec) {
        if (stack == null || stack.isEmpty() || spec == null || spec.isBlank()) {
            return false;
        }
        return matchesItemOrTag(itemId(stack), spec);
    }

    /** Checks whether {@code candidateItemId} matches either an exact item ID or a {@code #tag} ({@code forge:}/{@code c:}/{@code minecraft:}). */
    public static boolean matchesItemOrTag(@Nullable String candidateItemId, @Nullable String spec) {
        if (candidateItemId == null || candidateItemId.isBlank() || spec == null || spec.isBlank()) {
            return false;
        }
        String normItem = candidateItemId.trim().toLowerCase(Locale.ROOT);
        String trimmed = spec.trim().toLowerCase(Locale.ROOT);
        if (trimmed.startsWith("#")) {
            return CommonTagAliases.matchesTagSpec(normItem, trimmed, ITEM_TAG_MATCHER);
        }
        return normItem.equals(trimmed);
    }

    /**
     * Handles standard common-tagged wrench ({@code #forge:tools/wrench}, {@code #forge:wrenches})
     * right-click rotation and shift-right-click dismantling on Mnera machines.
     *
     * @param excludeMheraWrench when {@code true}, skips {@code mhera:wrench}/{@code mhera:electric_wrench}
     *                           so Machinera's native {@code WrenchTarget} hook handles them without double-firing
     * @return {@code true} if the wrench interaction was handled
     */
    public static boolean handleGenericWrenchInteraction(
            Level level,
            BlockPos pos,
            BlockState state,
            Player player,
            InteractionHand hand,
            ItemStack held,
            Direction hitFace,
            boolean excludeMheraWrench
    ) {
        if (held == null || held.isEmpty()) {
            return false;
        }
        String id = itemId(held);
        boolean isMheraWrench = "mhera:wrench".equals(id) || "mhera:electric_wrench".equals(id);
        if (excludeMheraWrench && isMheraWrench) {
            return false;
        }
        boolean isWrench = isMheraWrench || CommonTagAliases.isWrenchTag(id, ITEM_TAG_MATCHER);
        if (!isWrench) {
            return false;
        }
        if (level.isClientSide) {
            return true;
        }
        boolean creative = player != null && player.isCreative();
        if (player != null && player.isShiftKeyDown()) {
            if (!creative && held.isDamageableItem()) {
                held.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
            }
            level.destroyBlock(pos, true, player);
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7f, 1.1f);
            return true;
        }
        if (state.hasProperty(HorizontalDirectionalBlock.FACING)) {
            if (!creative && player != null && held.isDamageableItem()) {
                held.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
            }
            Direction current = state.getValue(HorizontalDirectionalBlock.FACING);
            Direction target = hitFace.getAxis().isHorizontal() ? hitFace : current.getClockWise();
            if (target == current) {
                target = target.getClockWise();
            }
            level.setBlock(pos, state.setValue(HorizontalDirectionalBlock.FACING, target), Block.UPDATE_ALL);
            level.playSound(null, pos, ForgeCompat.uiButtonClickSound(), SoundSource.BLOCKS, 0.6f, 1.2f);
            return true;
        }
        return false;
    }

    /** Resolves the localized display name of an item ID from Forge's live item registry. */
    public static String localizedItemName(@Nullable String itemId, @Nullable String enchantSpec) {
        if (itemId == null || itemId.isBlank()) {
            return "";
        }
        ItemStack stack = createStack(itemId, 1, "", enchantSpec);
        return stack.isEmpty() ? itemId : stack.getHoverName().getString();
    }

    /** Converts {@link BlockPos} to pure-Java {@link BlockPos3i}. */
    public static BlockPos3i toCore(BlockPos pos) {
        return new BlockPos3i(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Converts pure-Java {@link BlockPos3i} to {@link BlockPos}. */
    public static BlockPos toMc(BlockPos3i pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    /** Returns {@code true} if {@code stack} is recognized as legal tender in {@link LegalTenderRegistry}. */
    public static boolean isLegalTender(ItemStack stack) {
        return stack != null && !stack.isEmpty() && LegalTenderRegistry.global().isLegalTender(itemId(stack));
    }

    /** Returns the face value in UC of all legal-tender coins/notes in {@code stack}, or {@code 0} if not tender. */
    public static long coinStackValue(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0L;
        }
        long unit = LegalTenderRegistry.global().valueOf(itemId(stack));
        return unit <= 0L ? 0L : Math.multiplyExact(unit, stack.getCount());
    }

    /** Counts total physical UC value in a player's inventory. */
    public static long countPlayerCash(Player player) {
        long total = 0L;
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            total += coinStackValue(inv.getItem(i));
        }
        return total;
    }

    /**
     * Attempts to collect at least {@code requiredUc} from {@code cashContainer} (if provided) and
     * {@code player}'s inventory, automatically returning exact change if a higher denomination
     * legal-tender instrument had to be broken.
     *
     * @return {@code true} if payment succeeded
     */
    public static boolean consumePhysicalCash(
            Player player,
            @Nullable Container cashContainer,
            long requiredUc,
            boolean mheraLoaded
    ) {
        if (requiredUc <= 0L) {
            return true;
        }
        long available = 0L;
        if (cashContainer != null) {
            for (int i = 0; i < cashContainer.getContainerSize(); i++) {
                available += coinStackValue(cashContainer.getItem(i));
            }
        }
        available += countPlayerCash(player);
        if (available < requiredUc) {
            return false;
        }

        LegalTenderRegistry tenderRegistry = LegalTenderRegistry.global();
        long collected = 0L;
        // Take from dedicated cash slot first
        if (cashContainer != null) {
            for (int i = 0; i < cashContainer.getContainerSize() && collected < requiredUc; i++) {
                ItemStack stack = cashContainer.getItem(i);
                long unit = tenderRegistry.valueOf(itemId(stack));
                if (unit <= 0L) {
                    continue;
                }
                long need = requiredUc - collected;
                int take = (int) Math.min(stack.getCount(), (need + unit - 1L) / unit);
                if (take > 0) {
                    stack.shrink(take);
                    if (stack.isEmpty()) {
                        cashContainer.setItem(i, ItemStack.EMPTY);
                    }
                    cashContainer.setChanged();
                    collected += unit * take;
                }
            }
        }

        // Take remaining from player inventory (lowest-to-highest pass, then break larger if needed)
        Inventory inv = player.getInventory();
        for (int pass = 0; pass < 2 && collected < requiredUc; pass++) {
            for (int i = 0; i < inv.getContainerSize() && collected < requiredUc; i++) {
                ItemStack stack = inv.getItem(i);
                long unit = tenderRegistry.valueOf(itemId(stack));
                if (unit <= 0L) {
                    continue;
                }
                long need = requiredUc - collected;
                if (pass == 0 && unit > need) {
                    continue;
                }
                int take = (int) Math.min(stack.getCount(), pass == 0 ? (need / unit) : ((need + unit - 1L) / unit));
                if (take > 0) {
                    stack.shrink(take);
                    if (stack.isEmpty()) {
                        inv.setItem(i, ItemStack.EMPTY);
                    }
                    collected += unit * take;
                }
            }
        }

        long change = collected - requiredUc;
        if (change > 0L) {
            giveCoinsToPlayer(player, change, mheraLoaded);
        }
        return true;
    }

    /** Creates canonical legal-tender {@link ItemStack}s representing {@code amountUc} via {@link LegalTenderRegistry}. */
    public static List<ItemStack> createCoinStacks(long amountUc, boolean mheraLoaded) {
        List<ItemStack> result = new ArrayList<>();
        if (amountUc <= 0L) {
            return result;
        }
        Predicate<String> modLoaded = mod -> mheraLoaded && "mhera".equals(mod);
        Map<LegalTenderSpec, Integer> decomposed = LegalTenderRegistry.global().decompose(
                amountUc,
                spec -> spec.dispensable()
                        && (getItem(spec.canonicalItemId(modLoaded)) != null || getItem(spec.primaryItemId()) != null)
        );
        if (decomposed.isEmpty()) {
            // Safety fallback to built-in CurrencyDenomination decomposition
            Map<CurrencyDenomination, Integer> fallback = CurrencyDenomination.decompose(amountUc);
            for (Map.Entry<CurrencyDenomination, Integer> entry : fallback.entrySet()) {
                String cid = entry.getKey().canonicalItemId(mheraLoaded);
                Item item = getItem(cid);
                if (item == null) {
                    item = getItem(entry.getKey().mneraItemId());
                }
                appendSplitStacks(result, item, entry.getValue());
            }
            return result;
        }
        for (Map.Entry<LegalTenderSpec, Integer> entry : decomposed.entrySet()) {
            LegalTenderSpec spec = entry.getKey();
            Item item = getItem(spec.canonicalItemId(modLoaded));
            if (item == null) {
                item = getItem(spec.primaryItemId());
            }
            appendSplitStacks(result, item, entry.getValue());
        }
        return result;
    }

    private static void appendSplitStacks(List<ItemStack> out, @Nullable Item item, int count) {
        if (item == null || count <= 0) {
            return;
        }
        int remaining = count;
        int maxStack = Math.max(1, item.getMaxStackSize());
        while (remaining > 0) {
            int split = Math.min(remaining, maxStack);
            out.add(new ItemStack(item, split));
            remaining -= split;
        }
    }

    /** Gives optimal-denomination coin stacks to {@code player}, dropping excess at feet. */
    public static void giveCoinsToPlayer(Player player, long amountIc, boolean mheraLoaded) {
        for (ItemStack coin : createCoinStacks(amountIc, mheraLoaded)) {
            if (!player.getInventory().add(coin)) {
                player.drop(coin, false);
            }
        }
    }

    /**
     * Parses a blueprint block-state spec such as {@code "minecraft:oak_stairs[facing=north,half=bottom]"}
     * into a live {@link BlockState}. Falls back to {@link Blocks#AIR} if the block ID is unknown.
     */
    public static BlockState parseBlockState(String spec) {
        if (spec == null || spec.isBlank()) {
            return Blocks.AIR.defaultBlockState();
        }
        String trimmed = spec.trim();
        int bracket = trimmed.indexOf('[');
        String blockIdStr = bracket >= 0 ? trimmed.substring(0, bracket).trim() : trimmed;
        ResourceLocation rl = parse(blockIdStr);
        if (rl == null || !ForgeRegistries.BLOCKS.containsKey(rl)) {
            return Blocks.AIR.defaultBlockState();
        }
        Block block = ForgeRegistries.BLOCKS.getValue(rl);
        if (block == null) {
            return Blocks.AIR.defaultBlockState();
        }
        BlockState state = block.defaultBlockState();
        if (bracket >= 0 && trimmed.endsWith("]")) {
            String propsBody = trimmed.substring(bracket + 1, trimmed.length() - 1);
            StateDefinition<Block, BlockState> def = block.getStateDefinition();
            for (String pair : propsBody.split(",")) {
                int eq = pair.indexOf('=');
                if (eq <= 0 || eq >= pair.length() - 1) {
                    continue;
                }
                String propName = pair.substring(0, eq).trim();
                String propVal = pair.substring(eq + 1).trim();
                Property<?> prop = def.getProperty(propName);
                if (prop != null) {
                    state = applyProperty(state, prop, propVal);
                }
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState applyProperty(BlockState state, Property<T> prop, String raw) {
        Optional<T> parsed = prop.getValue(raw);
        return parsed.map(v -> state.setValue(prop, v)).orElse(state);
    }
}
