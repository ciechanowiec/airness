package eu.ciechanowiec.airness.governance.bytecode;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.java.JavaParsing;
import eu.ciechanowiec.airness.governance.java.Suppressions;
import java.lang.classfile.Attributes;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.LineNumberInfo;
import java.lang.classfile.attribute.LineNumberTableAttribute;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * The suppressions of the project structure check, which a source declares as {@link SuppressWarnings} naming a
 * rule's identifier on the class or method a finding is about, or on a class around it.
 *
 * <p>The annotation never reaches a class file, so the source is read: the class file names the source file it was
 * compiled from, and the source's own tree locates the declaration. Every suppression a judged source declares for
 * one of the check's rules has to set a finding aside, so one left behind by a repair is reported, as every other
 * exception that reaches nothing is.
 */
final class StructureSuppressions {

    private static final Pattern ENTRY = Pattern.compile("line (\\d+): (.+)");
    private static final Set<String> IDS = Stream.of(StructureRule.values()).map(StructureRule::id)
        .collect(Collectors.toUnmodifiableSet());

    private final ProjectClasses project;
    private final Map<Path, List<Declaration>> parsed;
    private final Set<String> used;

    /**
     * Reads the sources of the given build as its findings ask for them.
     *
     * @param project the classes of the build
     */
    StructureSuppressions(ProjectClasses project) {
        this.project = project;
        this.parsed = new HashMap<>();
        this.used = new HashSet<>();
    }

    /**
     * Whether a source sets the finding aside, which also marks that suppression as used.
     *
     * @param finding the finding
     * @return whether it is suppressed
     */
    boolean suppresses(StructureFinding finding) {
        return finding.holders().stream().anyMatch(holder -> this.suppressedAt(finding, holder));
    }

    /**
     * Every suppression of one of the check's rules that the sources of the judged modules declare and no finding
     * used, which only the findings already asked about can tell.
     *
     * @param modules the modules of the build
     * @return one entry per suppression that sets nothing aside, naming its source and line
     */
    List<String> unused(Collection<CompiledModule> modules) {
        return modules.stream().filter(CompiledModule::judged).flatMap(module -> module.sources().stream()).distinct()
            .flatMap(root -> ModuleOutput.files(root, ".java").stream()).flatMap(
                file -> Repository.readText(file).stream().flatMap(text -> Suppressions.in(text).stream())
                    .map(ENTRY::matcher).filter(Matcher::matches)
                    .filter(entry -> IDS.contains(entry.group(2)))
                    .filter(entry -> !this.used.contains(mark(file, Integer.parseInt(entry.group(1)), entry.group(2))))
                    .map(entry -> file + ": line " + entry.group(1) + ": " + entry.group(2) + " sets no finding aside")
            ).toList();
    }

    private boolean suppressedAt(StructureFinding finding, String holder) {
        Optional<CompiledClass> type = this.project.find(holder);
        Optional<Path> file = type.flatMap(StructureSuppressions::source);
        List<String> path = type.map(this::path).orElse(List.of());
        List<Declaration> declarations = file.map(this::declarations).orElse(List.of());
        String rule = finding.rule().id();
        Stream<Declaration> members = finding.member().filter(_ -> path.size() == this.depth(holder))
            .stream().flatMap(member -> this.members(declarations, path, member));
        Stream<Declaration> classes = declarations.stream().filter(Declaration::type)
            .filter(declaration -> prefix(declaration.classes(), path))
            .sorted((first, second) -> second.classes().size() - first.classes().size());
        Optional<Long> suppressing = Stream.concat(members, classes)
            .flatMap(declaration -> Optional.ofNullable(declaration.rules().get(rule)).stream()).findFirst();
        suppressing.ifPresent(line -> this.used.add(mark(file.orElseThrow(), line, rule)));
        return suppressing.isPresent();
    }

    private Stream<Declaration> members(List<Declaration> declarations, List<String> path, MemberKey member) {
        List<Declaration> named = declarations.stream().filter(declaration -> !declaration.type())
            .filter(declaration -> declaration.classes().equals(path) && declaration.method().equals(member.name()))
            .filter(declaration -> declaration.parameters() == member.parameters()).toList();
        OptionalInt line = this.firstLine(member);
        List<Declaration> placed = named.stream().filter(
            declaration -> line.isPresent() && declaration.start() <= line.getAsInt()
                && line.getAsInt() <= declaration.end()
        ).toList();
        return placed.isEmpty() ? named.stream() : placed.stream();
    }

    // The first line of the method's code, which places it among overloads of one name and parameter count.
    private OptionalInt firstLine(MemberKey member) {
        return this.project.find(member.owner()).flatMap(type -> type.method(member.name(), member.descriptor()))
            .flatMap(MethodModel::code).stream()
            .flatMap(code -> code.findAttribute(Attributes.lineNumberTable()).stream())
            .map(LineNumberTableAttribute::lineNumbers).flatMap(List::stream)
            .mapToInt(LineNumberInfo::lineNumber).min();
    }

    // The simple names of the class and of the named classes around it, outermost first, up to the first anonymous
    // one, whose source declares no name to find it by.
    private List<String> path(CompiledClass type) {
        List<Optional<String>> names = new ArrayList<>();
        Optional<CompiledClass> current = Optional.of(type);
        while (current.isPresent()) {
            names.addFirst(current.flatMap(CompiledClass::simpleName));
            current = current.flatMap(CompiledClass::enclosing).flatMap(this.project::find);
        }
        return names.stream().takeWhile(Optional::isPresent).map(Optional::orElseThrow).toList();
    }

    private int depth(String holder) {
        return Math.toIntExact(
            Stream.iterate(
                this.project.find(holder), Optional::isPresent,
                current -> current.flatMap(CompiledClass::enclosing).flatMap(this.project::find)
            ).count()
        );
    }

    private static boolean prefix(List<String> classes, List<String> path) {
        return classes.size() <= path.size() && path.subList(0, classes.size()).equals(classes);
    }

    private static Optional<Path> source(CompiledClass type) {
        return type.sourceFile().flatMap(
            name -> type.module().sources().stream().map(root -> root.resolve(type.packageName()).resolve(name))
                .filter(Files::isRegularFile).findFirst()
        );
    }

    private List<Declaration> declarations(Path file) {
        return this.parsed.computeIfAbsent(
            file, source -> JavaParsing.parsed(
                source, Repository.readText(source).orElse(""), "suppressions",
                (unit, positions) -> new DeclarationScanner(unit, positions).declarations()
            )
        );
    }

    private static String mark(Path file, long line, String rule) {
        return file + ":" + line + ":" + rule;
    }

    /**
     * A class or method declaration of a source, with the check's rules its {@link SuppressWarnings} names.
     *
     * @param classes    the simple names of the class, or of the class declaring the method, outermost first
     * @param method     the method's name, {@code <init>} for a constructor, empty for a class
     * @param parameters how many parameters the method declares
     * @param start      the first line of the declaration
     * @param end        the last line of the declaration
     * @param rules      the line of the annotation by each rule it names
     */
    private record Declaration(
        List<String> classes, String method, int parameters, long start, long end, Map<String, Long> rules
    ) {

        boolean type() {
            return this.method.isEmpty();
        }
    }

    /**
     * Walks one parsed source and records each named class and each method in it.
     */
    private static final class DeclarationScanner extends TreeScanner<@Nullable Void, @Nullable Void> {

        private final CompilationUnitTree unit;
        private final SourcePositions positions;
        private final Deque<String> classes;
        private final List<Declaration> found;

        DeclarationScanner(CompilationUnitTree unit, SourcePositions positions) {
            this.unit = unit;
            this.positions = positions;
            this.classes = new ArrayDeque<>();
            this.found = new ArrayList<>();
        }

        List<Declaration> declarations() {
            this.scan(this.unit, null);
            return List.copyOf(this.found);
        }

        @Override
        public @Nullable Void visitClass(ClassTree node, @Nullable Void nothing) {
            String name = node.getSimpleName().toString();
            if (name.isEmpty()) {
                return super.visitClass(node, null);
            }
            this.classes.addLast(name);
            this.declare(node, node.getModifiers(), "", 0);
            try {
                return super.visitClass(node, null);
            } finally {
                this.classes.removeLast();
            }
        }

        @Override
        public @Nullable Void visitMethod(MethodTree node, @Nullable Void nothing) {
            this.declare(node, node.getModifiers(), node.getName().toString(), node.getParameters().size());
            return super.visitMethod(node, null);
        }

        private void declare(Tree node, ModifiersTree modifiers, String method, int parameters) {
            Map<String, Long> rules = modifiers.getAnnotations().stream()
                .filter(annotation -> annotation.getAnnotationType().toString().endsWith("SuppressWarnings"))
                .flatMap(
                    annotation -> IDS.stream().filter(id -> annotation.toString().contains('"' + id + '"'))
                        .map(id -> Map.entry(id, this.line(annotation)))
                ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue, Math::min));
            this.found.add(
                new Declaration(
                    List.copyOf(this.classes), method, parameters, this.line(node),
                    this.unit.getLineMap().getLineNumber(this.positions.getEndPosition(this.unit, node)), rules
                )
            );
        }

        private long line(Tree node) {
            return this.unit.getLineMap().getLineNumber(this.positions.getStartPosition(this.unit, node));
        }
    }
}
