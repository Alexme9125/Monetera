package com.monetera.mnera.forge.mixin;

import java.util.List;
import java.util.Set;
import net.minecraftforge.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Optional Mixin gate ensuring {@code Mhera*Mixin} classes are NEVER applied or loaded
 * when Machinera ({@code ic2}) is absent, guaranteeing pure-Vanilla standalone boot.
 */
public final class MneraForgeMixinPlugin implements IMixinConfigPlugin {

    private boolean mheraPresent = false;

    @Override
    public void onLoad(String mixinPackage) {
        this.mheraPresent = detectMheraPresent();
    }

    private boolean detectMheraPresent() {
        try {
            if (FMLLoader.getLoadingModList() != null
                    && FMLLoader.getLoadingModList().getModFileById("mhera") != null) {
                return true;
            }
        } catch (Throwable ignored) {
            // Fall through to resource check
        }
        try {
            ClassLoader cl = MneraForgeMixinPlugin.class.getClassLoader();
            return cl != null && cl.getResource("com/machinera/mhera/Machinera.class") != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName != null && (mixinClassName.contains(".Mhera") || targetClassName.startsWith("com.machinera."))) {
            return mheraPresent;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
