/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */

package com.viglet.dumont.connector.plugin.assets.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.viglet.dumont.connector.assets.commons.DumOcrSettings;
import com.viglet.dumont.connector.plugin.assets.persistence.model.DumAssetsSource;

/** The OCR settings an assets source's run parses its files with (roadmap D357). */
class DumAssetsSourceOcrSettingsTest {

    @Test
    void aSourceThatSetsNothingParsesWithTheDefaults() {
        assertThat(DumAssetsStructuredSource.ocrSettingsOf(new DumAssetsSource()).isDefault()).isTrue();
    }

    @Test
    void aSourceParsesWithItsOwnSettings() {
        DumAssetsSource source = DumAssetsSource.builder().name("Docs").ocrInlineImages(true)
                .ocrLanguage("por+eng").ocrDpi(300).ocrMinCharsPerPage(40).ocrMaxUnmappedCharsPerPage(5f).build();

        assertThat(DumAssetsStructuredSource.ocrSettingsOf(source))
                .isEqualTo(new DumOcrSettings(true, "por+eng", 300, 40, 5f));
    }

    @Test
    void aStoredValueTikaWouldRejectFallsBackToTheDefaults() {
        DumAssetsSource source = DumAssetsSource.builder().name("Docs").ocrDpi(10).build();

        assertThat(DumAssetsStructuredSource.ocrSettingsOf(source)).isEqualTo(DumOcrSettings.DEFAULTS);
    }
}
