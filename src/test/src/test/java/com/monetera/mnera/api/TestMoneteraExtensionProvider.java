package com.monetera.mnera.api;

import com.monetera.mnera.api.commerce.CategorySpec;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.core.GoodsCategory;
import com.monetera.mnera.core.TradeGood;

import java.util.List;

/**
 * Test {@link MoneteraExtensionProvider} registered via
 * {@code META-INF/services/com.monetera.mnera.api.MoneteraExtensionProvider} to verify
 * automatic {@link java.util.ServiceLoader} discovery, idempotency, and persistence across
 * reloadable datapack layer clears.
 */
public final class TestMoneteraExtensionProvider implements MoneteraExtensionProvider {

    public static final String EXTENSION_ID = "testaddon:commercial_suite";
    public static final String TEST_GOOD_ID = "testaddon:star_spice";
    public static final String TEST_ITEM_ID = "testaddon:star_spice_jar";
    public static final String TEST_CATEGORY_ID = "testaddon:exotic_spices";
    public static final String TEST_TENDER_ID = "testaddon:trade_bond_100k";
    public static final String TEST_TENDER_ITEM_ID = "testaddon:trade_bond";

    @Override
    public String extensionId() {
        return EXTENSION_ID;
    }

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public void register(MoneteraExtensionContext context) {
        context.categories().register(new CategorySpec(
                TEST_CATEGORY_ID,
                "category.testaddon.exotic_spices",
                false,
                false,
                1.25,
                1.0,
                1.0,
                1.2,
                GoodsCategory.FOOD_FINE));

        context.registerTradeGood(
                TradeGood.builder(TEST_GOOD_ID, TEST_ITEM_ID, TEST_CATEGORY_ID, 240L)
                        .levelRange(2, 12)
                        .build());

        context.legalTenders().register(new LegalTenderSpec(
                TEST_TENDER_ID,
                TEST_TENDER_ITEM_ID,
                List.of(),
                100_000L,
                true,
                true,
                null,
                null,
                64,
                null));
    }
}
