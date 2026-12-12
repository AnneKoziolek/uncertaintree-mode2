package uncertaintree.mode2;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ObjLongConsumer;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.ParseTree;
import tools.vitruv.dsls.vitruvocl.VitruvOCLLexer;
import tools.vitruv.dsls.vitruvocl.VitruvOCLParser;
import tools.vitruv.dsls.vitruvocl.common.ErrorCollector;
import tools.vitruv.dsls.vitruvocl.evaluator.EvaluationVisitor;
import tools.vitruv.dsls.vitruvocl.pipeline.MetamodelWrapperInterface;
import tools.vitruv.dsls.vitruvocl.symboltable.ScopeAnnotator;
import tools.vitruv.dsls.vitruvocl.symboltable.SymbolTableBuilder;
import tools.vitruv.dsls.vitruvocl.symboltable.SymbolTableImpl;
import tools.vitruv.dsls.vitruvocl.typechecker.TypeCheckVisitor;

/**
 * One OCL invariant, evaluated with VitruvOCL's own stages in the order of
 * {@code VitruvOCLCompiler.compile(String)}: parse, symbol table, type check, evaluation
 * (without a transaction, as {@code ConstraintEvaluations.evaluateFresh} does for a plain
 * invariant). The verdict is VitruvOCL's: satisfied if the evaluation recorded no violation
 * ({@code ConstraintEvaluations.render}).
 *
 * <p>The parse tree and its token stream are kept between evaluations, across the analyses of one
 * worker: they are a function of the invariant's text only, and the later stages keep their
 * results outside the tree (scope annotator, {@code ParseTreeProperty} of node types). Symbol
 * table, type check and evaluation are redone on every call with fresh objects, as the compiler
 * does. (On {@code main}, with MultiModelOCL, the same caching was used.)
 */
final class OclPipeline {
    final String name;
    private final String text;

    /** Parse trees by invariant text, shared by all analyses of a worker (it serves one request at a time). */
    private static final Map<String, Parsed> PARSED = new ConcurrentHashMap<>();

    private record Parsed(ParseTree tree, CommonTokenStream tokens, boolean syntaxErrors) {}

    OclPipeline(String text, int index) {
        this.text = text;
        this.name = nameOf(text, index);
    }

    /** Declared invariant name, or "inv&lt;index+1&gt;" for an unnamed {@code inv:}. */
    static String nameOf(String text, int index) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\binv\\s*(\\w*)\\s*:").matcher(text);
        return m.find() && !m.group(1).isEmpty() ? m.group(1) : "inv" + (index + 1);
    }

    /** Verdict on the model behind {@code wrapper}; false on any compile or evaluation error, as on main. */
    boolean evaluate(MetamodelWrapperInterface wrapper, ObjLongConsumer<String> timing) {
        long t = System.nanoTime();
        Parsed parsed = PARSED.get(text);
        if (parsed == null) {
            CommonTokenStream tokens = new CommonTokenStream(new VitruvOCLLexer(CharStreams.fromString(text)));
            VitruvOCLParser parser = new VitruvOCLParser(tokens);
            ParseTree tree = parser.contextDeclCS();
            parsed = new Parsed(tree, tokens, parser.getNumberOfSyntaxErrors() > 0);
            PARSED.put(text, parsed);
            timing.accept("parse", System.nanoTime() - t);
            t = System.nanoTime();
        }
        if (parsed.syntaxErrors()) {
            return false;
        }
        ParseTree tree = parsed.tree();
        ErrorCollector errors = new ErrorCollector();
        SymbolTableImpl symbols = new SymbolTableImpl(wrapper);
        ScopeAnnotator scopes = new ScopeAnnotator();
        new SymbolTableBuilder(symbols, wrapper, errors, scopes).visit(tree);
        if (errors.hasErrors()) {
            return false;
        }
        TypeCheckVisitor types = new TypeCheckVisitor(symbols, wrapper, errors, scopes);
        types.setTokenStream(parsed.tokens());
        types.visit(tree);
        timing.accept("symbolsAndTypes", System.nanoTime() - t);
        if (errors.hasErrors()) {
            return false;
        }
        t = System.nanoTime();
        EvaluationVisitor evaluator = new EvaluationVisitor(symbols, wrapper, errors, types.getNodeTypes(), List.of(), false);
        Object v = evaluator.visit(tree);
        timing.accept("evaluate", System.nanoTime() - t);
        return v != null && !errors.hasErrors() && evaluator.getViolationRecords().isEmpty();
    }

    /** Compile errors of the invariant on {@code wrapper}, for diagnosis (empty if it compiles). */
    String diagnose(MetamodelWrapperInterface wrapper) {
        tools.vitruv.dsls.vitruvocl.pipeline.ConstraintResult r =
                tools.vitruv.dsls.vitruvocl.pipeline.VitruvOCL.evaluateConstraint(text, wrapper);
        return r.isSuccess() ? "" : r.toDetailedErrorString();
    }
}
