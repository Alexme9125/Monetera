package com.monetera.mnera.api.peripheral;

import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.ledger.LedgerReceipt;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.VillageTradeOrder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure-Java query and conservation-enforced trading facade for external computer/peripheral mods
 * (such as Computera {@code cpera}, market ticker displays, and quantitative automation scripts).
 *
 * <p>All write operations enforce authorization checks and strict monetary/item conservation so
 * peripherals can never conjure currency or items out of thin air.
 */
public interface CommercialPeripheralApi {

    /**
     * Read-only macro-economic indicator snapshot.
     *
     * @param cpi current CPI index
     * @param inflationState inflation regime classification
     * @param totalMoneySupply global money supply {@code M} in UC
     * @param unbankedCash net unbanked cash in circulation
     * @param bankTotal combined personal, company, and custom bank balances
     * @param villageTotal combined village municipal treasuries
     * @param rollingGoodsCirculation rolling goods circulation EMA {@code Q}
     * @param partneredVillageCount active partnered village count
     * @param activeEventIds IDs of currently active macro market events
     */
    record MacroSnapshot(
            double cpi,
            MacroEconomyEngine.InflationState inflationState,
            long totalMoneySupply,
            long unbankedCash,
            long bankTotal,
            long villageTotal,
            double rollingGoodsCirculation,
            int partneredVillageCount,
            List<String> activeEventIds) {

        public MacroSnapshot {
            activeEventIds = activeEventIds == null ? List.of() : List.copyOf(activeEventIds);
        }
    }

    /**
     * Quoted buy/sell market ticker entry for a single trade good.
     *
     * @param goodId trade good ID
     * @param itemId item registry ID
     * @param categoryId open category ID
     * @param baseUnitPriceUc catalog base unit price in UC
     * @param villageBuyPriceUc quoted village buy order unit price in UC
     * @param villageSellPriceUc quoted village sell order unit price in UC
     * @param netSupplyFlow current per-item net supply flow
     */
    record MarketQuoteView(
            String goodId,
            String itemId,
            String categoryId,
            long baseUnitPriceUc,
            long villageBuyPriceUc,
            long villageSellPriceUc,
            double netSupplyFlow) {
    }

    /**
     * Authorized account balance view.
     *
     * @param accountId target account identifier
     * @param balanceUc current balance in UC
     * @param exists whether the account exists
     */
    record AccountBalanceView(AccountId accountId, long balanceUc, boolean exists) {
    }

    /**
     * Read-only village commercial summary.
     *
     * @param villageId village UUID
     * @param villageName display name
     * @param dimensionId dimension registry key
     * @param hubPos hub block coordinate
     * @param level village level
     * @param population villager population
     * @param partnered whether partnered
     * @param villageBalanceUc municipal treasury balance in UC
     * @param cumulativeTradeVolumeUc cumulative trade volume in UC
     * @param activeOrderCount number of active orders
     */
    record VillageSummaryView(
            UUID villageId,
            String villageName,
            String dimensionId,
            BlockPos3i hubPos,
            int level,
            int population,
            boolean partnered,
            long villageBalanceUc,
            long cumulativeTradeVolumeUc,
            int activeOrderCount) {
    }

    /**
     * Outcome of executing a conserved village Hub trade order from a peripheral.
     *
     * @param success {@code true} if the trade settled
     * @param executedQty quantity of items settled
     * @param totalUc total UC settled
     * @param messageKey status/failure localization key
     */
    record PeripheralTradeResult(boolean success, int executedQty, long totalUc, String messageKey) {
    }

    /**
     * Returns a real-time snapshot of macro-economic indicators.
     *
     * @param currentTick current world tick
     * @return macro snapshot
     */
    MacroSnapshot getMacroSnapshot(long currentTick);

    /**
     * Returns up to {@code maxEntries} most recent CPI history snapshots in chronological order.
     *
     * @param maxEntries maximum number of history snapshots ({@code <= 0} returns all)
     * @return immutable list of snapshots
     */
    List<MacroEconomyEngine.PriceSnapshot> getPriceHistory(int maxEntries);

    /**
     * Quotes village buy and sell unit prices for a good ID or item ID.
     *
     * @param goodIdOrItemId trade good ID or item registry ID
     * @param villageId optional target village UUID (nullable for reference Lv 1 neutral quote)
     * @param season active season (nullable defaults to {@link Season#NONE})
     * @return optional market quote
     */
    Optional<MarketQuoteView> quoteGood(String goodIdOrItemId, UUID villageId, Season season);

    /**
     * Quotes all goods in the active catalog for market ticker displays.
     *
     * @param villageId optional target village UUID (nullable for reference quote)
     * @param season active season (nullable defaults to {@link Season#NONE})
     * @return unmodifiable list of market quotes
     */
    List<MarketQuoteView> listMarketQuotes(UUID villageId, Season season);

    /**
     * Reads an account's balance if {@code actorUuid} is authorized to view it.
     *
     * @param actorUuid acting player UUID
     * @param accountId target account identifier
     * @return optional balance view (empty if unauthorized)
     */
    Optional<AccountBalanceView> getAccountBalance(UUID actorUuid, AccountId accountId);

    /**
     * Lists known villages.
     *
     * @param partneredOnly {@code true} to include only partnered villages
     * @return unmodifiable list of village summaries
     */
    List<VillageSummaryView> listVillages(boolean partneredOnly);

    /**
     * Lists active trade orders for a village.
     *
     * @param villageId village UUID
     * @return unmodifiable list of active trade orders (empty if village not found)
     */
    List<VillageTradeOrder> getVillageOrders(UUID villageId);

    /**
     * Executes a strictly conserved account-to-account UC transfer authorized by {@code actorUuid}.
     *
     * @param actorUuid acting player UUID (must own/govern {@code from})
     * @param from source account
     * @param to destination account
     * @param amountUc positive amount in UC
     * @param memo optional transaction memo
     * @param timestamp world tick or epoch millis
     * @return ledger receipt
     */
    LedgerReceipt transferFunds(
            UUID actorUuid,
            AccountId from,
            AccountId to,
            long amountUc,
            String memo,
            long timestamp);

    /**
     * Executes a conserved trade against a partnered village's active Hub order, enforcing
     * authorization, real Hub Inbound/Outbound inventory bounds, and strict monetary conservation.
     *
     * @param actorUuid acting player UUID
     * @param villageId target village UUID
     * @param orderId target order ID
     * @param quantity requested item quantity ({@code >= 1})
     * @param timestamp world tick or epoch millis
     * @return peripheral trade outcome
     */
    PeripheralTradeResult executeVillageOrder(
            UUID actorUuid,
            UUID villageId,
            String orderId,
            int quantity,
            long timestamp);
}
