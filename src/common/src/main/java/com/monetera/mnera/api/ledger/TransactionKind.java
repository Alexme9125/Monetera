package com.monetera.mnera.api.ledger;

import com.monetera.mnera.core.BankAccountManager;

import java.util.Locale;
import java.util.Objects;

/**
 * Open, namespaced transaction kind identifier generalizing
 * {@link BankAccountManager.TransactionType} so financial extensions can record domain-specific
 * ledger entries (taxes, fees, loan disbursements/repayments, interest, dividends, escrow, freight).
 *
 * @param id normalized lowercase namespaced kind ID (e.g. {@code "mnera:trade_buy"}, {@code "bankmod:loan_repay"})
 */
public record TransactionKind(String id) {

    public static final TransactionKind DEPOSIT = new TransactionKind("mnera:deposit");
    public static final TransactionKind WITHDRAW = new TransactionKind("mnera:withdraw");
    public static final TransactionKind TRANSFER_OUT = new TransactionKind("mnera:transfer_out");
    public static final TransactionKind TRANSFER_IN = new TransactionKind("mnera:transfer_in");
    public static final TransactionKind TRADE_BUY = new TransactionKind("mnera:trade_buy");
    public static final TransactionKind TRADE_SELL = new TransactionKind("mnera:trade_sell");
    public static final TransactionKind NEGOTIATION = new TransactionKind("mnera:negotiation");
    public static final TransactionKind COMPANY_DISSOLVE = new TransactionKind("mnera:company_dissolve");
    public static final TransactionKind SYSTEM_ADJUST = new TransactionKind("mnera:system_adjust");

    /** Recurring transfer from the partnership account into the village treasury. */
    public static final TransactionKind VILLAGE_WAGES = new TransactionKind("mnera:village_wages");

    public static final TransactionKind TAX = new TransactionKind("mnera:tax");
    public static final TransactionKind FEE = new TransactionKind("mnera:fee");
    public static final TransactionKind LOAN_DISBURSE = new TransactionKind("mnera:loan_disburse");
    public static final TransactionKind LOAN_REPAY = new TransactionKind("mnera:loan_repay");
    public static final TransactionKind INTEREST = new TransactionKind("mnera:interest");
    public static final TransactionKind DIVIDEND = new TransactionKind("mnera:dividend");
    public static final TransactionKind ESCROW_LOCK = new TransactionKind("mnera:escrow_lock");
    public static final TransactionKind ESCROW_RELEASE = new TransactionKind("mnera:escrow_release");
    public static final TransactionKind FREIGHT = new TransactionKind("mnera:freight");
    public static final TransactionKind CONTRACT_SETTLE = new TransactionKind("mnera:contract_settle");
    public static final TransactionKind EXCHANGE = new TransactionKind("mnera:exchange");

    /** Validates and normalizes the transaction kind identifier. */
    public TransactionKind {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("TransactionKind id must not be blank");
        }
        String lower = id.trim().toLowerCase(Locale.ROOT);
        id = lower.contains(":") ? lower : ("mnera:" + lower);
    }

    /**
     * Creates a {@link TransactionKind} from a namespaced or bare identifier.
     *
     * @param id kind identifier
     * @return normalized {@link TransactionKind}
     */
    public static TransactionKind of(String id) {
        return new TransactionKind(id);
    }

    /**
     * Converts a legacy {@link BankAccountManager.TransactionType} into a {@link TransactionKind}.
     *
     * @param type legacy transaction type
     * @return matching {@link TransactionKind}
     */
    public static TransactionKind fromLegacy(BankAccountManager.TransactionType type) {
        Objects.requireNonNull(type, "type must not be null");
        return switch (type) {
            case DEPOSIT -> DEPOSIT;
            case WITHDRAW -> WITHDRAW;
            case TRANSFER_OUT -> TRANSFER_OUT;
            case TRANSFER_IN -> TRANSFER_IN;
            case TRADE_BUY -> TRADE_BUY;
            case TRADE_SELL -> TRADE_SELL;
            case VILLAGE_WAGES -> VILLAGE_WAGES;
            case NEGOTIATION -> NEGOTIATION;
            case COMPANY_DISSOLVE -> COMPANY_DISSOLVE;
            case SYSTEM_ADJUST -> SYSTEM_ADJUST;
        };
    }

    /**
     * Maps this open kind back to a legacy {@link BankAccountManager.TransactionType}, falling back
     * to {@link BankAccountManager.TransactionType#SYSTEM_ADJUST} for custom kinds.
     *
     * @return legacy transaction type
     */
    public BankAccountManager.TransactionType toLegacyOrSystemAdjust() {
        return switch (id) {
            case "mnera:deposit" -> BankAccountManager.TransactionType.DEPOSIT;
            case "mnera:withdraw" -> BankAccountManager.TransactionType.WITHDRAW;
            case "mnera:transfer_out" -> BankAccountManager.TransactionType.TRANSFER_OUT;
            case "mnera:transfer_in" -> BankAccountManager.TransactionType.TRANSFER_IN;
            case "mnera:trade_buy" -> BankAccountManager.TransactionType.TRADE_BUY;
            case "mnera:trade_sell" -> BankAccountManager.TransactionType.TRADE_SELL;
            case "mnera:village_wages" -> BankAccountManager.TransactionType.VILLAGE_WAGES;
            case "mnera:negotiation" -> BankAccountManager.TransactionType.NEGOTIATION;
            case "mnera:company_dissolve" -> BankAccountManager.TransactionType.COMPANY_DISSOLVE;
            default -> BankAccountManager.TransactionType.SYSTEM_ADJUST;
        };
    }

    @Override
    public String toString() {
        return id;
    }
}
