package com.monetera.mnera.menu;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.HubLayout;
import com.monetera.mnera.world.MneraDataLoader;
import java.util.Collections;
import java.util.Map;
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
 * Container menu for the Village Cooperation Hub ({@code mnera:cooperation_hub}),
 * aligned pixel-for-pixel with {@code gui/cooperation_hub.png} (adaptive).
 */
public final class CooperationHubMenu extends AbstractContainerMenu {
    private final boolean serverSide;

    private LegalTenderRegistry tenders() {
        return serverSide ? LegalTenderRegistry.global() : MneraDataLoader.clientLegalTenders();
    }


    private final Container localContainer;
    private final SimpleContainer cashContainer = new SimpleContainer(1);
    private final Inventory inventory;
    private HubLayout geometry = HubLayout.ORIGINAL;
    private final BlockPos pos;
    private Map<String, Object> syncedSnapshot = Collections.emptyMap();
    private int syncRevision = 0;

    /** Client-side constructor from extra menu buffer. */
    public CooperationHubMenu(int syncId, Inventory playerInventory, FriendlyByteBuf buf) {
        this(syncId, playerInventory, buf.readBlockPos());
    }

    private CooperationHubMenu(int syncId, Inventory playerInventory, BlockPos pos) {
        this(syncId, playerInventory, resolveLocalContainer(playerInventory, pos), pos);
    }

    /** Server-side constructor backed by live {@link CooperationHubBlockEntity}. */
    public CooperationHubMenu(int syncId, Inventory playerInventory, CooperationHubBlockEntity hub) {
        this(syncId, playerInventory, hub.localContainer(), hub.getBlockPos());
    }

    private CooperationHubMenu(
            int syncId,
            Inventory playerInventory,
            Container localContainer,
            BlockPos pos
    ) {
        super(MneraRegistries.COOPERATION_HUB_MENU.get(), syncId);
        this.serverSide = playerInventory.player instanceof net.minecraft.server.level.ServerPlayer;
        this.localContainer = localContainer;
        this.pos = pos;

        this.inventory = playerInventory;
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
                    return tenders().isDepositable(MneraNative.itemId(stack));
                }
            };
        }
        if (index < 3) {
            int storageSlot = index == 1 ? CooperationHubBlockEntity.LOCAL_SLOT_UPGRADE_0
                    : CooperationHubBlockEntity.LOCAL_SLOT_UPGRADE_1;
            return new Slot(localContainer, storageSlot, x, y) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return TriModePowerMath.isSupportedHubUpgrade(MneraNative.itemId(stack), MneraNative::itemIdHasTag);
                }

                @Override
                public int getMaxStackSize() {
                    return 1;
                }
            };
        }
        return new Slot(inventory, index < 30 ? index + 6 : index - 30, x, y);
    }

    private static Container resolveLocalContainer(Inventory inv, BlockPos pos) {
        if (inv.player != null && inv.player.level().getBlockEntity(pos) instanceof CooperationHubBlockEntity be) {
            return be.localContainer();
        }
        return new SimpleContainer(CooperationHubBlockEntity.LOCAL_INVENTORY_SIZE);
    }

    public BlockPos blockPos() {
        return pos;
    }

    /** Returns the per-player isolated physical cash slot container for this open menu. */
    public Container cashContainer() {
        return cashContainer;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        clearContainer(player, cashContainer);
    }

    public Map<String, Object> snapshot() {
        return syncedSnapshot;
    }

    public int syncRevision() {
        return syncRevision;
    }

    public void applyClientSync(String json) {
        try {
            this.syncedSnapshot = JsonLite.parseObject(json);
            this.syncRevision++;
        } catch (Exception ignored) {
            // Keep prior snapshot
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return localContainer.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        int localCount = CooperationHubBlockEntity.LOCAL_INVENTORY_SIZE;

        if (index < localCount) {
            if (!moveItemStackTo(stack, localCount, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else if (tenders().isDepositable(MneraNative.itemId(stack))) {
            if (!moveItemStackTo(stack, 0, 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (TriModePowerMath.isSupportedHubUpgrade(MneraNative.itemId(stack), MneraNative::itemIdHasTag)) {
            if (!moveItemStackTo(stack, 1, localCount, false)) {
                return ItemStack.EMPTY;
            }
        } else {
            return ItemStack.EMPTY;
        }

        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }
}
