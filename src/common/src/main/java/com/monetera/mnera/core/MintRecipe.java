package com.monetera.mnera.core;

import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.api.currency.PrimitiveMintPolicyRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Data-driven recipe for the Primitive Minting Machine ({@code mnera:primitive_mint_machine})
 * and the electric Industrial Minting Machine ({@code mnera:mint_machine}), as well as custom
 * multi-input minting extensions.
 *
 * <p>Supports {@code 1..N} metal/alloy ingredients producing either a standard
 * {@link CurrencyDenomination} or a registered {@link LegalTenderSpec}, with FE energy cost,
 * tick duration, optional mod gate, and a {@code primitiveAllowed} flag (backed by extensible
 * {@link PrimitiveMintPolicyRegistry} admission policies).
 */
public final class MintRecipe {

    private static final Set<String> PRIMITIVE_VANILLA_TAGS = Set.of(
            "ingots/copper",
            "ingots/iron",
            "ingots/gold",
            "gems/emerald"
    );

    private final String id;
    private final List<MintIngredient> ingredients;
    private final CurrencyDenomination outputDenomination;
    private final LegalTenderSpec outputTender;
    private final int outputCount;
    private final int energyFe;
    private final int durationTicks;
    private final String requiredModId;
    private final boolean primitiveAllowed;

    /**
     * Constructs an immutable minting recipe, inferring {@code primitiveAllowed}
     * from registered {@link PrimitiveMintPolicyRegistry} policies and the built-in default rule.
     *
     * @param id unique recipe ID (e.g. {@code "mnera:mint_iron_5"})
     * @param ingredients {@code 1..N} input ingredients
     * @param outputDenomination minted coin denomination
     * @param outputCount minted coin quantity (>= 1)
     * @param energyFe base energy cost in FE (>= 1)
     * @param durationTicks base processing time in ticks (>= 1)
     * @param requiredModId optional mod ID required for this recipe to be active, or {@code null}
     */
    public MintRecipe(
            String id,
            List<MintIngredient> ingredients,
            CurrencyDenomination outputDenomination,
            int outputCount,
            int energyFe,
            int durationTicks,
            String requiredModId
    ) {
        this(
                id,
                ingredients,
                outputDenomination,
                outputCount,
                energyFe,
                durationTicks,
                requiredModId,
                inferDefaultPrimitiveAllowed(ingredients, outputDenomination, requiredModId)
        );
    }

    /**
     * Constructs an immutable minting recipe with an explicit {@code primitiveAllowed} flag.
     *
     * @param id unique recipe ID (e.g. {@code "mnera:mint_iron_5"})
     * @param ingredients {@code 1..N} input ingredients
     * @param outputDenomination minted coin denomination
     * @param outputCount minted coin quantity (>= 1)
     * @param energyFe base energy cost in FE (>= 1)
     * @param durationTicks base processing time in ticks (>= 1)
     * @param requiredModId optional mod ID required for this recipe to be active, or {@code null}
     * @param primitiveAllowed whether {@code mnera:primitive_mint_machine} can mint this recipe
     */
    public MintRecipe(
            String id,
            List<MintIngredient> ingredients,
            CurrencyDenomination outputDenomination,
            int outputCount,
            int energyFe,
            int durationTicks,
            String requiredModId,
            boolean primitiveAllowed
    ) {
        this(
                id,
                ingredients,
                Objects.requireNonNull(outputDenomination, "outputDenomination must not be null"),
                LegalTenderSpec.fromDenomination(outputDenomination),
                outputCount,
                energyFe,
                durationTicks,
                requiredModId,
                primitiveAllowed
        );
    }

    /**
     * Constructs an immutable minting recipe producing an open {@link LegalTenderSpec} (such as a
     * custom commercial note or bond), supporting {@code 1..N} ingredients.
     *
     * @param id unique recipe ID
     * @param ingredients {@code 1..N} input ingredients
     * @param outputTender output legal tender specification
     * @param outputCount minted unit quantity (>= 1)
     * @param energyFe base energy cost in FE (>= 1)
     * @param durationTicks base processing duration in ticks (>= 1)
     * @param requiredModId optional required mod ID (nullable)
     * @param primitiveAllowed whether the Primitive Minting Machine can execute this recipe
     */
    public MintRecipe(
            String id,
            List<MintIngredient> ingredients,
            LegalTenderSpec outputTender,
            int outputCount,
            int energyFe,
            int durationTicks,
            String requiredModId,
            boolean primitiveAllowed
    ) {
        this(
                id,
                ingredients,
                Objects.requireNonNull(outputTender, "outputTender must not be null").legacyDenomination(),
                outputTender,
                outputCount,
                energyFe,
                durationTicks,
                requiredModId,
                primitiveAllowed
        );
    }

    private MintRecipe(
            String id,
            List<MintIngredient> ingredients,
            CurrencyDenomination outputDenomination,
            LegalTenderSpec outputTender,
            int outputCount,
            int energyFe,
            int durationTicks,
            String requiredModId,
            boolean primitiveAllowed
    ) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("MintRecipe id must not be blank");
        }
        if (ingredients == null || ingredients.isEmpty()) {
            throw new IllegalArgumentException("MintRecipe must have at least 1 ingredient: " + id);
        }
        for (MintIngredient ing : ingredients) {
            if (ing == null) {
                throw new IllegalArgumentException("MintRecipe ingredient must not be null: " + id);
            }
        }
        this.id = id.trim();
        this.ingredients = Collections.unmodifiableList(new ArrayList<>(ingredients));
        this.outputTender = Objects.requireNonNull(outputTender, "outputTender must not be null");
        this.outputDenomination = outputDenomination != null
                ? outputDenomination
                : CurrencyDenomination.fromValue(outputTender.faceValueUc()).orElse(null);
        if (outputCount <= 0) {
            throw new IllegalArgumentException("outputCount must be positive: " + outputCount);
        }
        if (energyFe <= 0) {
            throw new IllegalArgumentException("energyFe must be positive: " + energyFe);
        }
        if (durationTicks <= 0) {
            throw new IllegalArgumentException("durationTicks must be positive: " + durationTicks);
        }
        this.outputCount = outputCount;
        this.energyFe = energyFe;
        this.durationTicks = durationTicks;
        this.requiredModId = (requiredModId == null || requiredModId.isBlank()) ? null : requiredModId.trim();
        this.primitiveAllowed = primitiveAllowed;
    }

    /**
     * Evaluates primitive-mint admission by consulting {@link PrimitiveMintPolicyRegistry#global()}
     * first, then falling back to the built-in default rule (pure-Vanilla {@code 1x..100x},
     * 1 or 2 ingredients, no {@code requiredModId}).
     *
     * @param ingredients input ingredients
     * @param outputDenomination minted denomination
     * @param requiredModId optional mod ID
     * @return {@code true} if allowed on {@code mnera:primitive_mint_machine}
     */
    public static boolean inferDefaultPrimitiveAllowed(
            List<MintIngredient> ingredients,
            CurrencyDenomination outputDenomination,
            String requiredModId
    ) {
        if (outputDenomination == null) {
            return false;
        }
        return inferDefaultPrimitiveAllowed(ingredients, outputDenomination.value(), requiredModId);
    }

    /**
     * Evaluates primitive-mint admission for an open face value in UC.
     *
     * @param ingredients input ingredients
     * @param unitFaceValueUc output unit face value in UC
     * @param requiredModId optional mod ID
     * @return {@code true} if allowed on {@code mnera:primitive_mint_machine}
     */
    public static boolean inferDefaultPrimitiveAllowed(
            List<MintIngredient> ingredients,
            long unitFaceValueUc,
            String requiredModId
    ) {
        if (unitFaceValueUc <= 0L || ingredients == null || ingredients.isEmpty()) {
            return false;
        }
        Optional<Boolean> policyDecision = PrimitiveMintPolicyRegistry.global()
                .evaluate(ingredients, unitFaceValueUc, requiredModId);
        if (policyDecision.isPresent()) {
            return policyDecision.get();
        }
        if (ingredients.size() > 2) {
            return false;
        }
        if (requiredModId != null && !requiredModId.isBlank()) {
            return false;
        }
        if (unitFaceValueUc > CurrencyDenomination.X100.value()) {
            return false;
        }
        for (MintIngredient ing : ingredients) {
            if (ing == null) {
                return false;
            }
            if (ing.isTag()) {
                String raw = ing.spec().substring(1);
                int colon = raw.indexOf(':');
                String path = colon >= 0 ? raw.substring(colon + 1) : raw;
                if (!PRIMITIVE_VANILLA_TAGS.contains(path)) {
                    return false;
                }
            } else if (!ing.spec().startsWith("minecraft:")) {
                return false;
            }
        }
        return true;
    }

    /** @return unique recipe identifier */
    public String id() {
        return id;
    }

    /** @return {@code 1..N} required input ingredients */
    public List<MintIngredient> ingredients() {
        return ingredients;
    }

    /** @return number of input ingredient slots required ({@code >= 1}) */
    public int ingredientCount() {
        return ingredients.size();
    }

    /** @return {@code true} if this recipe uses two input ingredients */
    public boolean isDualIngredient() {
        return ingredients.size() == 2;
    }

    /** @return {@code true} if this recipe requires 2 or more input ingredients */
    public boolean isMultiIngredient() {
        return ingredients.size() > 1;
    }

    /**
     * Returns the standard {@link CurrencyDenomination} if this recipe outputs a built-in coin
     * denomination, or {@code null} for non-standard custom legal tender outputs.
     *
     * @return currency denomination, or {@code null} for custom tender face values
     */
    public CurrencyDenomination outputDenomination() {
        return outputDenomination;
    }

    /** @return full {@link LegalTenderSpec} produced by this recipe */
    public LegalTenderSpec outputTender() {
        return outputTender;
    }

    /** @return face value of a single minted output item in UC */
    public long unitFaceValueUc() {
        return outputTender.faceValueUc();
    }

    /** @return minted output stack count */
    public int outputCount() {
        return outputCount;
    }

    /** @return total face value in UC injected into global money supply on completion */
    public long totalFaceValue() {
        return Math.multiplyExact(outputTender.faceValueUc(), outputCount);
    }

    /** @return base energy cost in FE */
    public int energyFe() {
        return energyFe;
    }

    /** @return base processing duration in ticks */
    public int durationTicks() {
        return durationTicks;
    }

    /** @return optional required mod ID, or {@code null} if always available */
    public String requiredModId() {
        return requiredModId;
    }

    /** @return {@code true} if the burnable-fuel {@code mnera:primitive_mint_machine} can mint this recipe */
    public boolean primitiveAllowed() {
        return primitiveAllowed;
    }

    /**
     * Resolves the canonical minted output item ID ({@code mhera:coin} for {@code X1} when
     * Machinera is loaded).
     *
     * @param mheraLoaded whether {@code mhera} is loaded
     * @return output item ID
     */
    public String outputItemId(boolean mheraLoaded) {
        return outputTender.canonicalItemId(mheraLoaded);
    }

    /**
     * Resolves the canonical minted output item ID using a general mod-loaded predicate.
     *
     * @param modLoaded mod-loaded predicate (nullable)
     * @return canonical output item ID
     */
    public String outputItemId(Predicate<String> modLoaded) {
        return outputTender.canonicalItemId(modLoaded);
    }

    /**
     * Serializes this recipe to a JSON-compatible map.
     *
     * @return ordered map
     */
    public Map<String, Object> toDataMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        List<Map<String, Object>> ingList = new ArrayList<>(ingredients.size());
        for (MintIngredient ing : ingredients) {
            ingList.add(ing.toDataMap());
        }
        map.put("ingredients", ingList);
        if (outputDenomination != null && outputTender.tenderId().equals(outputDenomination.mneraItemId())) {
            map.put("outputDenomination", outputDenomination.name());
        } else {
            map.put("outputTenderId", outputTender.tenderId());
            map.put("outputItemId", outputTender.primaryItemId());
            map.put("outputFaceValueUc", outputTender.faceValueUc());
        }
        map.put("outputCount", outputCount);
        map.put("fe_cost", energyFe);
        map.put("durationTicks", durationTicks);
        map.put("primitive_allowed", primitiveAllowed);
        if (requiredModId != null) {
            map.put("requiredModId", requiredModId);
        }
        return map;
    }

    /**
     * Parses a {@link MintRecipe} from a JSON map. Supports {@code 1..N} ingredients, built-in
     * denominations, and registered {@link LegalTenderSpec} outputs.
     *
     * @param map source JSON map
     * @return parsed recipe
     */
    public static MintRecipe fromDataMap(Map<String, Object> map) {
        Objects.requireNonNull(map, "recipe map must not be null");
        String id = JsonLite.requireString(map, "id");

        List<Object> rawIngs = JsonLite.asArray(map.get("ingredients"));
        if (rawIngs == null || rawIngs.isEmpty()) {
            throw new IllegalArgumentException("MintRecipe '" + id + "' must contain at least 1 ingredient");
        }
        List<MintIngredient> ingredients = new ArrayList<>(rawIngs.size());
        for (Object item : rawIngs) {
            if (item instanceof String) {
                ingredients.add(MintIngredient.ofSpec((String) item, 1));
            } else {
                Map<String, Object> ingMap = JsonLite.asObject(item);
                if (ingMap == null) {
                    throw new IllegalArgumentException("Invalid ingredient entry in MintRecipe '" + id + "'");
                }
                ingredients.add(MintIngredient.fromDataMap(ingMap));
            }
        }

        LegalTenderSpec resolvedTender = resolveOutputTender(id, map);

        int count = map.containsKey("outputCount")
                ? JsonLite.getInt(map, "outputCount", 1)
                : JsonLite.getInt(map, "count", 1);
        if (map.containsKey("energyEu") || map.containsKey("energy") ||
                (map.containsKey("fe_cost") && map.containsKey("energyFe"))) {
            throw new IllegalArgumentException("Ambiguous or legacy energy for " + id + ". Use fe_cost");
        }
        int energy = JsonLite.getInt(map, map.containsKey("fe_cost") ? "fe_cost" : "energyFe", 1600);
        int ticks = map.containsKey("durationTicks")
                ? JsonLite.getInt(map, "durationTicks", 80)
                : (map.containsKey("ticks") ? JsonLite.getInt(map, "ticks", 80) : JsonLite.getInt(map, "duration", 80));
        String modId = JsonLite.getString(map, "requiredModId", JsonLite.getString(map, "requiredMod", null));

        boolean defaultPrimitive = inferDefaultPrimitiveAllowed(ingredients, resolvedTender.faceValueUc(), modId);
        boolean primitiveAllowed;
        if (map.containsKey("primitive_allowed")) {
            primitiveAllowed = JsonLite.getBoolean(map, "primitive_allowed", defaultPrimitive);
        } else if (map.containsKey("primitiveAllowed")) {
            primitiveAllowed = JsonLite.getBoolean(map, "primitiveAllowed", defaultPrimitive);
        } else {
            primitiveAllowed = defaultPrimitive;
        }

        return new MintRecipe(id, ingredients, resolvedTender, count, energy, ticks, modId, primitiveAllowed);
    }

    private static LegalTenderSpec resolveOutputTender(String recipeId, Map<String, Object> map) {
        String tenderId = JsonLite.getString(map, "outputTenderId", null);
        if (tenderId != null && !tenderId.isBlank()) {
            Optional<LegalTenderSpec> fromReg = LegalTenderRegistry.global().getById(tenderId)
                    .or(() -> LegalTenderRegistry.global().findByItemId(tenderId));
            if (fromReg.isPresent()) {
                return fromReg.get();
            }
            String outItem = JsonLite.getString(map, "outputItemId", tenderId);
            long outVal = JsonLite.getLong(map, "outputFaceValueUc", 0L);
            if (outVal > 0L) {
                return LegalTenderSpec.of(tenderId, outItem, outVal, true, true);
            }
            throw new IllegalArgumentException("Unknown outputTenderId '" + tenderId + "' in MintRecipe '" + recipeId + "'");
        }

        Object denomObj = map.containsKey("outputDenomination")
                ? map.get("outputDenomination")
                : (map.containsKey("denomination") ? map.get("denomination") : map.get("output"));
        if (denomObj instanceof Number) {
            long val = ((Number) denomObj).longValue();
            Optional<CurrencyDenomination> denom = CurrencyDenomination.fromValue(val);
            if (denom.isPresent()) {
                return LegalTenderSpec.fromDenomination(denom.get());
            }
            for (LegalTenderSpec spec : LegalTenderRegistry.global().allTenders()) {
                if (spec.faceValueUc() == val) {
                    return spec;
                }
            }
            throw new IllegalArgumentException("Unknown denomination value: " + denomObj);
        } else if (denomObj instanceof String) {
            String specStr = (String) denomObj;
            Optional<CurrencyDenomination> denom = CurrencyDenomination.parse(specStr);
            if (denom.isPresent()) {
                return LegalTenderSpec.fromDenomination(denom.get());
            }
            Optional<LegalTenderSpec> tender = LegalTenderRegistry.global().getById(specStr)
                    .or(() -> LegalTenderRegistry.global().findByItemId(specStr));
            if (tender.isPresent()) {
                return tender.get();
            }
            throw new IllegalArgumentException("Unknown denomination spec: " + denomObj);
        }
        throw new IllegalArgumentException("MintRecipe '" + recipeId + "' missing valid outputDenomination or outputTenderId");
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MintRecipe)) {
            return false;
        }
        MintRecipe that = (MintRecipe) o;
        return outputCount == that.outputCount
                && energyFe == that.energyFe
                && durationTicks == that.durationTicks
                && primitiveAllowed == that.primitiveAllowed
                && id.equals(that.id)
                && ingredients.equals(that.ingredients)
                && outputTender.equals(that.outputTender)
                && Objects.equals(requiredModId, that.requiredModId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, ingredients, outputTender, outputCount, energyFe, durationTicks, requiredModId, primitiveAllowed);
    }

    @Override
    public String toString() {
        String outLabel = outputDenomination != null ? outputDenomination.name() : outputTender.tenderId();
        return "MintRecipe{" + id + ": " + ingredients + " -> " + outputCount + "x " + outLabel
                + (primitiveAllowed ? " [primitive]" : " [industrial]") + "}";
    }
}
