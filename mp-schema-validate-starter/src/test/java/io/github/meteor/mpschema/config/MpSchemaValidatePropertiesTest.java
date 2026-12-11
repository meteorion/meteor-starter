package io.github.meteor.mpschema.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MpSchemaValidatePropertiesTest {

    @Test
    void checksDefaultsToEnabledWhenTypeAbsent() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();

        assertThat(props.isCheckEnabled("table-exists")).isTrue();
        assertThat(props.isCheckEnabled("any-custom-type")).isTrue();
    }

    @Test
    void explicitFalseDisablesOnlyThatType() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getChecks().put("column-type", false);

        assertThat(props.isCheckEnabled("column-type")).isFalse();
        assertThat(props.isCheckEnabled("table-exists")).isTrue();
    }

    @Test
    void safeDefaults() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.isFailFast()).isFalse();
        assertThat(props.getMode()).isEqualTo(TypeCheckMode.LOOSE);
        assertThat(props.getBasePackages()).isEmpty();
        assertThat(props.getExcludeTables()).isEmpty();
        assertThat(props.getAlert().isEnabled()).isFalse();
        assertThat(props.getAlert().getType()).isEqualTo("wecom");
        assertThat(props.getAlert().getWecom().getMaxBytesPerMessage()).isEqualTo(2048);
    }

    @Test
    void excludedTablesAreMatchedCaseInsensitively() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setExcludeTables(List.of("t_log"));

        assertThat(props.isTableExcluded("t_log")).isTrue();
        assertThat(props.isTableExcluded("T_LOG")).isTrue();
        assertThat(props.isTableExcluded("t_order")).isFalse();
    }

    @Test
    void nullExcludeTablesDoesNotExplode() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setExcludeTables(null);

        assertThat(props.isTableExcluded("t_order")).isFalse();
    }
}
