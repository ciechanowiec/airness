package eu.ciechanowiec.airness.maven.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One module of a configuration as {@code tofu show -config -json} prints it, with what its variables are worth.
 *
 * <p>An expression has a value here when it is written out, or when it reads one variable whose value is written out:
 * by the module that calls this one, or as the variable's default. OpenTofu prints which variables an expression
 * reads and not what it does with them, so the text of the module has to show that it does nothing more.
 *
 * @param key       the key of the module, such as {@code app.database}, empty for the root module
 * @param module    the module
 * @param variables the value of a variable by its name
 * @param sources   the text of every module
 */
record ModuleScope(
    String key, JsonNode module, Function<String, Optional<String>> variables, ModuleSources sources
) {

    private static final String VARIABLE = "var.";

    /**
     * The root module, whose variables are worth their defaults, except those a file OpenTofu reads by itself sets.
     *
     * @param module  the root module
     * @param set     the variables a {@code terraform.tfvars} or {@code *.auto.tfvars} file sets
     * @param sources the text of every module
     * @return the scope
     */
    static ModuleScope root(JsonNode module, Set<String> set, ModuleSources sources) {
        return new ModuleScope(
            "", module,
            name -> Optional.of(name).filter(held -> !set.contains(held)).flatMap(held -> standard(module, held)),
            sources
        );
    }

    /**
     * The address the module's resources start with.
     *
     * @return the address, empty for the root module
     */
    String address() {
        return Stream.of(this.key.split("\\.")).filter(call -> !call.isEmpty()).map(call -> "module." + call + '.')
            .collect(Collectors.joining());
    }

    /**
     * This module and every module it calls, at any depth.
     *
     * @return the scopes, each caller before the modules it calls
     */
    Stream<ModuleScope> all() {
        return Stream.concat(
            Stream.of(this), this.module.path("module_calls").propertyStream().flatMap(call -> this.called(call).all())
        );
    }

    /**
     * What an argument is worth.
     *
     * @param argument    the argument
     * @param expressions the arguments of a resource or a module call
     * @return the value as text, empty when it is known only at deployment
     */
    Optional<String> value(String argument, JsonNode expressions) {
        JsonNode expression = expressions.path(argument);
        return written(expression.path("constant_value")).or(
            () -> Optional.of(expression.path("references")).filter(references -> references.size() == 1)
                .map(references -> references.path(0).asText())
                .filter(reference -> reference.startsWith(VARIABLE))
                .map(reference -> reference.substring(VARIABLE.length()))
                .filter(variable -> this.sources.whole(this.key, argument, variable))
                .flatMap(this.variables)
        );
    }

    private ModuleScope called(Map.Entry<String, JsonNode> call) {
        JsonNode child = call.getValue().path("module");
        JsonNode given = call.getValue().path("expressions");
        return new ModuleScope(
            this.key.isEmpty() ? call.getKey() : this.key + '.' + call.getKey(), child,
            name -> given.has(name) ? this.value(name, given) : standard(child, name), this.sources
        );
    }

    private static Optional<String> standard(JsonNode module, String variable) {
        return written(module.path("variables").path(variable).path("default"));
    }

    private static Optional<String> written(JsonNode value) {
        return Optional.of(value).filter(node -> node.isValueNode() && !node.isNull()).map(JsonNode::asText);
    }
}
