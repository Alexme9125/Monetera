package com.monetera.mnera.platform;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/**
 * NeoForge 1.21.1 BlockItem base supporting static localized tooltip keys and dynamic subclass lines.
 */
public class MneraTooltipBlockItem extends BlockItem {

    private final List<String> tooltipKeys;

    public MneraTooltipBlockItem(Block block, Properties properties, List<String> tooltipKeys) {
        super(block, properties);
        this.tooltipKeys = tooltipKeys == null ? List.of() : List.copyOf(tooltipKeys);
    }

    /** Hook for subclasses to append dynamic tooltip lines in a version-neutral way. */
    protected void addDynamicTooltips(ItemStack stack, Consumer<Component> adder) {
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltipComponents,
            TooltipFlag tooltipFlag
    ) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
        addDynamicTooltips(stack, tooltipComponents::add);
        for (int i = 0; i < tooltipKeys.size(); i++) {
            String key = tooltipKeys.get(i);
            ChatFormatting color =
                    key.startsWith("tooltip.mnera.electrical.")
                            ? ChatFormatting.GRAY
                            : (i == 0 ? ChatFormatting.AQUA : ChatFormatting.GRAY);
            tooltipComponents.add(Component.translatable(key).withStyle(color));
        }
    }
}
