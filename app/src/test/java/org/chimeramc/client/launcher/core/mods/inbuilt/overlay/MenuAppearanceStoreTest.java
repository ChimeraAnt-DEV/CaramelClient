package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The appearance string crosses into native code on every launch, so it is checked first. */
public class MenuAppearanceStoreTest {

    @Test
    public void theFullFormAsTheMenuWritesItIsAccepted() {
        assertTrue(MenuAppearanceStore.isValid("accent=F5A742;panel=101820;glass=70;on=1;text=1"));
    }

    @Test
    public void anySubsetInAnyOrderIsAccepted() {
        assertTrue(MenuAppearanceStore.isValid("text=2"));
        assertTrue(MenuAppearanceStore.isValid("glass=5;accent=fff"));
        assertTrue(MenuAppearanceStore.isValid("on=0;"));
    }

    @Test
    public void nullEmptyAndGarbageAreRejected() {
        assertFalse(MenuAppearanceStore.isValid(null));
        assertFalse(MenuAppearanceStore.isValid(""));
        assertFalse(MenuAppearanceStore.isValid("hello"));
        assertFalse(MenuAppearanceStore.isValid("accent=GGGGGG"));
    }

    @Test
    public void aValueOutOfShapeIsRejected() {
        assertFalse(MenuAppearanceStore.isValid("text=9"));
        assertFalse(MenuAppearanceStore.isValid("on=2"));
        assertFalse(MenuAppearanceStore.isValid("glass=1000"));
        assertFalse(MenuAppearanceStore.isValid("accent=1234567"));
    }

    @Test
    public void theFontAndMenuScaleAreAccepted() {
        assertTrue(MenuAppearanceStore.isValid(
                "accent=F5A742;panel=101820;glass=70;on=1;text=1;fs=1;ms=1"));
        assertTrue(MenuAppearanceStore.isValid("fs=1.4;ms=0.75"));
        assertFalse(MenuAppearanceStore.isValid("fs=abc"));
    }

    @Test
    public void theCornerRadiusAndTextShadowAreAccepted() {
        assertTrue(MenuAppearanceStore.isValid(
                "accent=F5A742;panel=101820;glass=70;on=1;text=1;fs=1;ms=1;cr=16;shd=0"));
        assertTrue(MenuAppearanceStore.isValid("cr=24;shd=1"));
        assertFalse(MenuAppearanceStore.isValid("cr=7"));
        assertFalse(MenuAppearanceStore.isValid("cr=25"));
        assertFalse(MenuAppearanceStore.isValid("shd=2"));
    }

    @Test
    public void theFontFamilyIsAccepted() {
        assertTrue(MenuAppearanceStore.isValid(
                "accent=F5A742;panel=101820;glass=70;on=1;text=1;fs=1;ms=1;cr=16;shd=0;ff=1"));
        assertTrue(MenuAppearanceStore.isValid("ff=0"));
        assertFalse(MenuAppearanceStore.isValid("ff=2"));
        assertFalse(MenuAppearanceStore.isValid("ff=1;evil=1"));
    }

    @Test
    public void unknownKeysAndInjectionAreRejected() {
        assertFalse(MenuAppearanceStore.isValid("accent=FFF;evil=1"));
        assertFalse(MenuAppearanceStore.isValid("accent=FFF\nglass=1"));
        assertFalse(MenuAppearanceStore.isValid("accent=FFF;;glass=1"));
    }

    @Test
    public void anOversizedStringIsRejected() {
        StringBuilder big = new StringBuilder("glass=1");
        for (int i = 0; i < 40; i++) big.append(";on=1");
        assertFalse(MenuAppearanceStore.isValid(big.toString()));
    }
}
