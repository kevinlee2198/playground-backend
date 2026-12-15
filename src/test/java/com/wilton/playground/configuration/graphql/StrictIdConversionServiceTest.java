package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.ResolvableType;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.graphql.data.GraphQlArgumentBinder;
import org.springframework.validation.BindException;

class StrictIdConversionServiceTest {

    private static final ResolvableType LONG = ResolvableType.forClass(Long.class);

    private final GraphQlArgumentBinder binder = new GraphQlArgumentBinder(
            GraphQlArgumentBinder.Options.create().conversionService(new StrictIdConversionService()));

    @Nested
    class Rejects {

        @ParameterizedTest(name = "[{index}]")
        @ValueSource(
                strings = {
                    "",
                    " ",
                    " 12 ",
                    "1 2",
                    "0x1F",
                    "#1F",
                    "-5",
                    "+5",
                    "١٢",
                    "1e3",
                    "9223372036854775808",
                    "86753098675309867530"
                })
        void anIdThatIsNotPlainDecimalDigits_inEveryLongShape(String id) {
            assertThatExceptionOfType(BindException.class).isThrownBy(() -> binder.bind(id, false, LONG));
            assertThatExceptionOfType(BindException.class)
                    .isThrownBy(() -> binder.bind(id, false, ResolvableType.forClass(long.class)));
            assertThatExceptionOfType(BindException.class)
                    .isThrownBy(() -> binder.bind(
                            List.of("1", id), false, ResolvableType.forClassWithGenerics(Set.class, Long.class)));
            assertThatExceptionOfType(BindException.class)
                    .isThrownBy(() -> binder.bind(
                            id, false, ResolvableType.forClassWithGenerics(ArgumentValue.class, Long.class)));
        }
    }

    @Nested
    class Accepts {

        @Test
        void plainDecimalDigits_includingLeadingZerosAndLongMax() throws BindException {
            assertThat(binder.bind("12", false, LONG)).isEqualTo(12L);
            assertThat(binder.bind("007", false, LONG)).isEqualTo(7L);
            assertThat(binder.bind(String.valueOf(Long.MAX_VALUE), false, LONG)).isEqualTo(Long.MAX_VALUE);
        }

        @Test
        void nullAndOmitted_asBefore() throws BindException {
            ResolvableType patch = ResolvableType.forClassWithGenerics(ArgumentValue.class, Long.class);

            assertThat(binder.bind(null, false, LONG)).isNull();
            assertThat(binder.bind(null, false, patch)).isEqualTo(ArgumentValue.ofNullable(null));
            assertThat(binder.bind(null, true, patch)).isEqualTo(ArgumentValue.omitted());
        }

        @Test
        void everyOtherConversion_keepsSpringDefaults() throws BindException {
            assertThat(binder.bind(" 12 ", false, ResolvableType.forClass(String.class)))
                    .isEqualTo(" 12 ");
            assertThat(binder.bind(5, false, LONG)).isEqualTo(5L);
            assertThat(binder.bind(" 12 ", false, ResolvableType.forClass(Integer.class)))
                    .isEqualTo(12);
        }
    }
}
