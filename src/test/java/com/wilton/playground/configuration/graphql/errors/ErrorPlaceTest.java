package com.wilton.playground.configuration.graphql.errors;

import static org.assertj.core.api.Assertions.assertThat;

import graphql.ExecutionInput;
import graphql.GraphQLError;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.MockedWiringFactory;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class ErrorPlaceTest {

    private static final GraphQLSchema SCHEMA = new SchemaGenerator()
            .makeExecutableSchema(
                    new SchemaParser().parse("""
                            type Query { thing(size: Int): Thing box: Box }
                            type Mutation { fill: Box }
                            interface Thing { label: String! }
                            type Bag implements Thing { label: String! }
                            type Box implements Thing { label: String! items: [Item!]! }
                            type Item { label: String! }
                            """),
                    RuntimeWiring.newRuntimeWiring()
                            .wiringFactory(new MockedWiringFactory())
                            .build());

    private static Stream<Arguments> places() {
        return Stream.of(
                Arguments.of("{ mine: box { label } }", List.of("mine"), "Query.box"),
                Arguments.of("{ box { items { mine: label } } }", List.of("box", "items", 3, "mine"), "Item.label"),
                Arguments.of("{ box { items { label } } }", List.of("box", "items", 3), "Box.items"),
                Arguments.of("{ thing { label } }", List.of("thing", "label"), "Bag.label or Box.label"),
                Arguments.of("{ thing { ... on Box { mine: label } } }", List.of("thing", "mine"), "Box.label"),
                Arguments.of(
                        "mutation { fill { ...Mine } } fragment Mine on Box { label }",
                        List.of("fill", "label"),
                        "Box.label"));
    }

    @ParameterizedTest
    @MethodSource("places")
    void of_namesTheSchemasOwnField(String document, List<Object> path, String place) {
        GraphQLError error = GraphQLError.newError().message("").path(path).build();

        ExecutionInput input = ExecutionInput.newExecutionInput(document).build();

        assertThat(new ErrorPlace(input, SCHEMA).of(error)).isEqualTo(place);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{ box", "{ mine }", "query($size: Int!) { thing(size: $size) { label } }"})
    void of_aDocumentThatCannotBeReadAgain_isAFixedWord(String document) {
        ExecutionInput input = ExecutionInput.newExecutionInput(document).build();
        GraphQLError error =
                GraphQLError.newError().message("").path(List.of("mine")).build();

        assertThat(new ErrorPlace(input, SCHEMA).of(error)).isEqualTo("an unknown field");
    }

    @Test
    void of_anErrorWithoutAPath_namesTheRootFields() {
        ExecutionInput input = ExecutionInput.newExecutionInput(
                        "query Mine($size: Int!) { mine: thing(size: $size) { label } box { label } }")
                .variables(Map.of("size", 2))
                .build();

        assertThat(new ErrorPlace(input, SCHEMA)
                        .of(GraphQLError.newError().message("").build()))
                .isEqualTo("Query.box or Query.thing");
    }
}
