package com.wilton.playground.statistic.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.StatCategory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

@Tag("conventions")
class StatSheetTest {

    @ParameterizedTest
    @EnumSource
    void everyField_readsWhatItWrites_andNoOtherFieldDoes(StatCategory category) {
        assertFieldsAreSeparate(StatSheets.of(category));
    }

    private static <T extends AbstractStatistic> void assertFieldsAreSeparate(StatSheet<T> sheet) {
        for (StatField<T> field : sheet.fields()) {
            T row = sheet.newRow().get();

            field.write(row, 1);

            assertThat(sheet.fields())
                    .filteredOn(other -> other.read(row) != null)
                    .extracting(StatField::name)
                    .as(
                            "Give %s its own getter and its own setter in the SHEET of %s",
                            field.name(), row.getClass().getSimpleName())
                    .containsExactly(field.name());
        }
    }
}
