package com.monetera.mnera.forge.gui;

import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.block.CooperationHubBlockEntity;
import com.monetera.mnera.forge.network.S2CHubSyncPacket;
import com.monetera.mnera.forge.util.ForgeCompat;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.HubLayout;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The cooperation hub keeps the cash, upgrades and player inventory on fixed slot IDs.
 * The warehouse is a separate paged view backed by the server's 1,000 storage slots.
 */
public class CooperationHubMenu extends AbstractContainerMenu {
    private final boolean serverSide;

    private LegalTenderRegistry tenders() {
        return serverSide ? LegalTenderRegistry.global() : MneraRuntimeData.clientLegalTenders();
    }


    public static final int CASH_SLOT_INDEX = 0;
    public static final int UPGRADE_0_INDEX = 1;
    public static final int UPGRADE_1_INDEX = 2;
    public static final int HUB_SLOTS = 3;

    private final BlockPos hubPos;
    @Nullable
    private final CooperationHubBlockEntity blockEntity;
    private final SimpleContainer cashContainer = new SimpleContainer(1);
    private final Inventory inventory;
    private HubLayout geometry = HubLayout.ORIGINAL;
    private final Container upgradeContainer;

    // Server-tracked warehouse view filter per open menu instance
    private CooperationHubStorage.Zone warehouseZone = CooperationHubStorage.Zone.INBOUND;
    private int warehousePage = 0;
    private String warehouseSearch = "";

    @Nullable
    private S2CHubSyncPacket latestSync;

    public CooperationHubMenu(int containerId, Inventory playerInv, FriendlyByteBuf extraData) {
        this(containerId, playerInv, extraData.readBlockPos());
    }

    private CooperationHubMenu(int containerId, Inventory playerInv, BlockPos pos) {
        this(containerId, playerInv, resolveBe(playerInv, pos), pos);
    }

    public CooperationHubMenu(int containerId, Inventory playerInv, CooperationHubBlockEntity be) {
        this(containerId, playerInv, be, be.getBlockPos());
    }

    private CooperationHubMenu(
            int containerId,
            Inventory playerInv,
            @Nullable CooperationHubBlockEntity be,
            BlockPos pos
    ) {
        super(MneraForgeRegistries.COOPERATION_HUB_MENU.get(), containerId);
        this.serverSide = playerInv.player instanceof net.minecraft.server.level.ServerPlayer;
        this.hubPos = pos;
        this.blockEntity = be;
        this.upgradeContainer = be != null ? be.upgradeContainer : new SimpleContainer(CooperationHubBlockEntity.UPGRADE_SLOTS);

        this.inventory = playerInv;
        for (int i = 0; i < HubLayout.INVENTORY_SLOTS; i++) addSlot(createSlot(i));
    }

    /** Repositions only the client views over the same containers. Server slot IDs never change. */
    public void layout(HubLayout next) {
        if (geometry.height() == next.height()) return;
        geometry = next;
        for (int i = 0; i < HubLayout.INVENTORY_SLOTS; i++) {
            Slot slot = createSlot(i);
            slot.index = i;
            slots.set(i, slot);
        }
    }

    private Slot createSlot(int index) {
        int x = geometry.slotX(index), y = geometry.slotY(index);
        if (index == 0) {
            return new Slot(cashContainer, 0, x, y) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return tenders().isDepositable(MneraIds.itemId(stack));
                }
            };
        }
        if (index < 3) {
            return new Slot(upgradeContainer, index - 1, x, y) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return TriModePowerMath.isSupportedHubUpgrade(MneraIds.itemId(stack), MneraIds.ITEM_TAG_MATCHER);
                }

                @Override
                public int getMaxStackSize() {
                    return 1;
                }
            };
        }
        return new Slot(inventory, index < 30 ? index + 6 : index - 30, x, y);
    }

    @Nullable
    private static CooperationHubBlockEntity resolveBe(Inventory inv, BlockPos pos) {
        if (ForgeCompat.level(inv.player) != null
                && ForgeCompat.level(inv.player).getBlockEntity(pos) instanceof CooperationHubBlockEntity be) {
            return be;
        }
        return null;
    }

    public BlockPos getHubPos() {
        return hubPos;
    }

    @Nullable
    public CooperationHubBlockEntity getBlockEntity() {
        return blockEntity;
    }

    public Container getCashContainer() {
        return cashContainer;
    }

    public CooperationHubStorage.Zone getWarehouseZone() {
        return warehouseZone;
    }

    public int getWarehousePage() {
        return warehousePage;
    }

    public String getWarehouseSearch() {
        return warehouseSearch;
    }

    public void setWarehouseView(CooperationHubStorage.Zone zone, int page, String search) {
        this.warehouseZone = zone == null ? CooperationHubStorage.Zone.INBOUND : zone;
        this.warehousePage = Math.max(0, page);
        this.warehouseSearch = search == null ? "" : search.trim();
    }

    @Nullable
    public S2CHubSyncPacket getLatestSync() {
        return latestSync;
    }

    public void setLatestSync(S2CHubSyncPacket sync) {
        this.latestSync = sync;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        // Return any coins left in the temporary cash slot back to player
        if (!ForgeCompat.level(player).isClientSide) {
            clearContainer(player, cashContainer);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return blockEntity == null || blockEntity.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < HUB_SLOTS) {
            if (!moveItemStackTo(stack, HUB_SLOTS, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (tenders().isDepositable(MneraIds.itemId(stack))) {
                if (!moveItemStackTo(stack, CASH_SLOT_INDEX, CASH_SLOT_INDEX + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (TriModePowerMath.isSupportedHubUpgrade(MneraIds.itemId(stack), MneraIds.ITEM_TAG_MATCHER)) {
                if (!moveItemStackTo(stack, UPGRADE_0_INDEX, UPGRADE_1_INDEX + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else {
                return ItemStack.EMPTY;
            }
        }
        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }
}
