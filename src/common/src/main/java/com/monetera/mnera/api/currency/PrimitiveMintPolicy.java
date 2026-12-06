package com.monetera.mnera.api.currency;

import com.monetera.mnera.core.MintIngredient;

import java.util.List;
import java.util.Optional;

/**
 * Extensible admission policy controlling whether a {@link com.monetera.mnera.core.MintRecipe}
 * is allowed on the burnable-fuel Primitive Minting Machine ({@code mnera:primitive_mint_machine})
 * when {@code primitiveAllowed} is not explicitly specified.
 *
 * <p>Policies are evaluated in ascending {@link #priority()} order. The first policy returning a
 * non-empty {@link Optional} decides eligibility; returning {@link Optional#empty()} defers to
 * subsequent policies and ultimately to Monetera's built-in pure-Vanilla {@code 1x..100x} rule.
 */
@FunctionalInterface
public interface PrimitiveMintPolicy {

    /**
     * Evaluates primitive-mint admission for a candidate recipe.
     *
     * @param ingredients input ingredient list ({@code 1..N})
     * @param unitFaceValueUc output face value per minted unit in UC
     * @param requiredModId optional required mod ID (nullable)
     * @return {@code Optional.of(true)} to allow, {@code Optional.of(false)} to reject,
     *         or {@link Optional#empty()} to defer
     */
    Optional<Boolean> evaluate(List<MintIngredient> ingredients, long unitFaceValueUc, String requiredModId);
}
