package com.monetera.mnera.block;

/**
 * Marker interface for Monetera machine blocks ({@code mint_machine}, {@code atm_machine})
 * that accept optional Machinera EU cables visually via the {@code #mhera:cable_connectable}
 * block tag.
 *
 * <p>Intentionally references ZERO Machinera classes so standalone Vanilla operation never
 * loads Machinera bytecode.
 */
public interface MneraPowerBlock {
}
