package com.jayway.jsonpath.internal.filter;

import com.jayway.jsonpath.internal.path.CompiledPath;
import com.jayway.jsonpath.internal.path.PredicateContextImpl;
import com.jayway.jsonpath.spi.json.JsonProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public class RelationalExpressionNode extends ExpressionNode {

    private static final Logger logger = LoggerFactory.getLogger(RelationalExpressionNode.class);

    private static final int FAST_NONE = 0;
    private static final int FAST_EXISTS = 1;
    private static final int FAST_NUMBER = 2;
    private static final int FAST_STRING_EQ = 3;
    private static final int FAST_BOOLEAN_EQ = 4;
    private static final int FAST_REGEX = 5;
    private static final int FAST_IN_STRINGS = 6;
    private static final int FAST_CONTAINS_STRING = 7;
    private static final int FAST_PATH_VS_PATH = 8;

    private final ValueNode left;
    private final RelationalOperator relationalOperator;
    private final ValueNode right;
    private final Evaluator evaluator;

    // Precomputed specialization fields for zero-allocation filter evaluation
    private final int fastMode;
    private final CompiledPath leftFastPath;
    private final boolean leftIsRootPath;
    private final CompiledPath rightFastPath;
    private final boolean rightIsRootPath;
    private final ValueNodes.NumberNode rightNumber;
    private final String rightString;
    private final boolean rightBoolean;
    private final Pattern rightPattern;

    public RelationalExpressionNode(ValueNode left, RelationalOperator relationalOperator, ValueNode right) {
        this.left = left;
        this.relationalOperator = relationalOperator;
        this.right = right;
        this.evaluator = EvaluatorFactory.createEvaluator(relationalOperator);

        int mode = FAST_NONE;
        CompiledPath lcp = null;
        boolean lRoot = false;
        CompiledPath rcp = null;
        boolean rRoot = false;
        ValueNodes.NumberNode rNum = null;
        String rStr = null;
        boolean rBool = false;
        Pattern rPat = null;

        if (left instanceof ValueNodes.PathNode lp && lp.getPath() instanceof CompiledPath cp && cp.isFastDefinite()) {
            lcp = cp;
            lRoot = cp.isRootPath();
            if (relationalOperator == RelationalOperator.EXISTS && lp.isExistsCheck() && right instanceof ValueNodes.BooleanNode bn) {
                mode = FAST_EXISTS;
                rBool = bn.getBoolean();
            } else if (!lp.isExistsCheck()) {
                if (right instanceof ValueNodes.NumberNode nn && nn.getNumber() != null && isNumericFastOp(relationalOperator)) {
                    mode = FAST_NUMBER;
                    rNum = nn;
                } else if (right instanceof ValueNodes.StringNode sn && isEqualityOp(relationalOperator)) {
                    mode = FAST_STRING_EQ;
                    rStr = sn.getString();
                } else if (right instanceof ValueNodes.BooleanNode bn && isEqualityOp(relationalOperator)) {
                    mode = FAST_BOOLEAN_EQ;
                    rBool = bn.getBoolean();
                } else if (relationalOperator == RelationalOperator.REGEX && right instanceof ValueNodes.PatternNode pn) {
                    mode = FAST_REGEX;
                    rPat = pn.getCompiledPattern();
                } else if ((relationalOperator == RelationalOperator.IN || relationalOperator == RelationalOperator.NIN)
                        && (right instanceof ValueNodes.ValueListNode || right instanceof ValueNodes.JsonNode)) {
                    mode = FAST_IN_STRINGS;
                } else if (relationalOperator == RelationalOperator.CONTAINS && right instanceof ValueNodes.StringNode sn) {
                    mode = FAST_CONTAINS_STRING;
                    rStr = sn.getString();
                } else if (right instanceof ValueNodes.PathNode rp && !rp.isExistsCheck()
                        && rp.getPath() instanceof CompiledPath rPath && rPath.isFastDefinite()
                        && isNumericFastOp(relationalOperator)) {
                    mode = FAST_PATH_VS_PATH;
                    rcp = rPath;
                    rRoot = rPath.isRootPath();
                }
            }
        }

        this.fastMode = mode;
        this.leftFastPath = lcp;
        this.leftIsRootPath = lRoot;
        this.rightFastPath = rcp;
        this.rightIsRootPath = rRoot;
        this.rightNumber = rNum;
        this.rightString = rStr;
        this.rightBoolean = rBool;
        this.rightPattern = rPat;

        if (logger.isTraceEnabled()) {
            logger.trace("ExpressionNode {}", toString());
        }
    }

    public boolean matchesOperands(ValueNode l, RelationalOperator op, ValueNode r) {
        return this.left == l && this.relationalOperator == op && this.right == r;
    }

    @Override
    public boolean containsCustomPredicate() {
        return relationalOperator == RelationalOperator.MATCHES;
    }

    private static boolean isPlainString(String s) {
        if (s.isEmpty()) {
            return true;
        }
        char c0 = s.charAt(0);
        if (c0 <= ' ' || c0 == '@' || c0 == '$' || c0 == '[' || c0 == '{' || c0 == '\'' || c0 == '"') {
            return false;
        }
        return s.indexOf('\\') == -1;
    }

    private static boolean isNumericFastOp(RelationalOperator op) {
        return op == RelationalOperator.LT || op == RelationalOperator.LTE
                || op == RelationalOperator.GT || op == RelationalOperator.GTE
                || op == RelationalOperator.EQ || op == RelationalOperator.NE
                || op == RelationalOperator.TSEQ || op == RelationalOperator.TSNE;
    }

    private static boolean isEqualityOp(RelationalOperator op) {
        return op == RelationalOperator.EQ || op == RelationalOperator.NE
                || op == RelationalOperator.TSEQ || op == RelationalOperator.TSNE;
    }

    @Override
    public String toString() {
        if (relationalOperator == RelationalOperator.EXISTS) {
            return left.toString();
        } else {
            return left.toString() + " " + relationalOperator.toString() + " " + right.toString();
        }
    }

    private static Object evalPathRaw(CompiledPath cp, boolean isRoot, PredicateContext ctx) {
        if (isRoot) {
            if (ctx instanceof PredicateContextImpl impl) {
                return impl.evaluateOrUndefined(cp);
            }
            return cp.evaluateDefiniteFast(ctx.root(), ctx.configuration(), true, true);
        }
        return cp.evaluateDefiniteFast(ctx.item(), ctx.configuration(), true, true);
    }

    private Object evalLeftRaw(PredicateContext ctx) {
        return evalPathRaw(leftFastPath, leftIsRootPath, ctx);
    }

    private static boolean isRawJsonContainer(Object val, PredicateContext ctx) {
        if (!(val instanceof List<?> || val instanceof java.util.Map<?, ?>)) {
            return false;
        }
        JsonProvider jp = ctx.configuration().jsonProvider();
        return jp instanceof com.jayway.jsonpath.spi.json.AbstractJsonProvider ajp && ajp.usesRawCollections();
    }

    private static boolean applyComparison(int cmp, RelationalOperator op) {
        return switch (op) {
            case LT -> cmp < 0;
            case LTE -> cmp <= 0;
            case GT -> cmp > 0;
            case GTE -> cmp >= 0;
            case EQ, TSEQ -> cmp == 0;
            case NE, TSNE -> cmp != 0;
            default -> false;
        };
    }

    @Override
    public boolean apply(PredicateContext ctx) {
        if (fastMode != FAST_NONE && !ctx.configuration().hasEvaluationListeners()) {
            switch (fastMode) {
                case FAST_EXISTS -> {
                    boolean exists = leftFastPath.evaluateDefiniteExists(ctx.item(), ctx.configuration().jsonProvider());
                    return exists == rightBoolean;
                }
                case FAST_NUMBER -> {
                    Object val = evalLeftRaw(ctx);
                    if (val instanceof Number n) {
                        return applyComparison(rightNumber.compareLeftNumberToThis(n), relationalOperator);
                    }
                    if (val == CompiledPath.NOT_FOUND || val == null || val instanceof Boolean) {
                        return relationalOperator == RelationalOperator.NE || relationalOperator == RelationalOperator.TSNE;
                    }
                    if (val instanceof String) {
                        if (relationalOperator == RelationalOperator.EQ || relationalOperator == RelationalOperator.NE) {
                            // Fall back to standard evaluator for string-to-number cross-type equality semantics
                            break;
                        }
                        return relationalOperator == RelationalOperator.TSNE;
                    }
                    if (isRawJsonContainer(val, ctx)) {
                        return relationalOperator == RelationalOperator.NE || relationalOperator == RelationalOperator.TSNE;
                    }
                    break;
                }
                case FAST_STRING_EQ -> {
                    Object val = evalLeftRaw(ctx);
                    if (val instanceof String s) {
                        boolean eq = s.equals(rightString);
                        return (relationalOperator == RelationalOperator.EQ || relationalOperator == RelationalOperator.TSEQ) ? eq : !eq;
                    }
                    if (val == CompiledPath.NOT_FOUND || val == null || val instanceof Boolean) {
                        return relationalOperator == RelationalOperator.NE || relationalOperator == RelationalOperator.TSNE;
                    }
                    if (val instanceof Number) {
                        if (relationalOperator == RelationalOperator.EQ || relationalOperator == RelationalOperator.NE) {
                            break;
                        }
                        return relationalOperator == RelationalOperator.TSNE;
                    }
                    if (isRawJsonContainer(val, ctx)) {
                        return relationalOperator == RelationalOperator.NE || relationalOperator == RelationalOperator.TSNE;
                    }
                    break;
                }
                case FAST_BOOLEAN_EQ -> {
                    Object val = evalLeftRaw(ctx);
                    if (val instanceof Boolean b) {
                        boolean eq = (b == rightBoolean);
                        return (relationalOperator == RelationalOperator.EQ || relationalOperator == RelationalOperator.TSEQ) ? eq : !eq;
                    }
                    if (val == CompiledPath.NOT_FOUND || val == null || val instanceof String || val instanceof Number
                            || isRawJsonContainer(val, ctx)) {
                        return relationalOperator == RelationalOperator.NE || relationalOperator == RelationalOperator.TSNE;
                    }
                    break;
                }
                case FAST_REGEX -> {
                    Object val = evalLeftRaw(ctx);
                    if (val instanceof String s) {
                        if (ctx instanceof PredicateContextImpl impl) {
                            return impl.matchesPattern(rightPattern, s);
                        }
                        return rightPattern.matcher(s).matches();
                    }
                    // Non-string (array, number, boolean, null, undefined) falls through to standard RegexpEvaluator
                    break;
                }
                case FAST_IN_STRINGS -> {
                    Object val = evalLeftRaw(ctx);
                    if (val instanceof String s) {
                        ValueNodes.ValueListNode vln;
                        if (right instanceof ValueNodes.JsonNode jn) {
                            ValueNode vn = jn.asValueListNode(ctx);
                            if (vn.isUndefinedNode()) {
                                return relationalOperator == RelationalOperator.NIN;
                            }
                            vln = vn.asValueListNode();
                        } else {
                            vln = (ValueNodes.ValueListNode) right;
                        }
                        Set<String> stringSet = vln.getAllStringsSet();
                        if (stringSet != null) {
                            boolean contains = stringSet.contains(s);
                            return relationalOperator == RelationalOperator.IN ? contains : !contains;
                        }
                    }
                    break;
                }
                case FAST_CONTAINS_STRING -> {
                    Object val = evalLeftRaw(ctx);
                    if (val instanceof String s) {
                        return s.contains(rightString);
                    }
                    if (val instanceof List<?> list
                            && ctx.configuration().jsonProvider() instanceof com.jayway.jsonpath.spi.json.AbstractJsonProvider ajp
                            && ajp.usesRawCollections()) {
                        boolean matched = false;
                        boolean allSafe = true;
                        for (int i = 0, size = list.size(); i < size; i++) {
                            Object elem = list.get(i);
                            if (elem instanceof String es && isPlainString(es)) {
                                if (!matched && es.equals(rightString)) {
                                    matched = true;
                                }
                            } else if (elem == null || elem instanceof Boolean) {
                                // Safe: converts to NullNode/BooleanNode without throwing and never equals StringNode
                            } else {
                                allSafe = false;
                                break;
                            }
                        }
                        if (allSafe) {
                            return matched;
                        }
                    } else if (val == CompiledPath.NOT_FOUND || val == null) {
                        return false;
                    }
                    break;
                }
            case FAST_PATH_VS_PATH -> {
                Object lVal = evalPathRaw(leftFastPath, leftIsRootPath, ctx);
                Object rVal = evalPathRaw(rightFastPath, rightIsRootPath, ctx);
                if (lVal instanceof Double ld && rVal instanceof Double rd) {
                    double a = ld, b = rd;
                    if (Double.isFinite(a) && Double.isFinite(b)) {
                        int cmp = a < b ? -1 : (a > b ? 1 : 0);
                        return applyComparison(cmp, relationalOperator);
                    }
                } else if (lVal instanceof Integer li && rVal instanceof Integer ri) {
                    return applyComparison(Integer.compare(li, ri), relationalOperator);
                } else if (lVal instanceof Long ll && rVal instanceof Long rl) {
                    return applyComparison(Long.compare(ll, rl), relationalOperator);
                } else if ((lVal instanceof Integer || lVal instanceof Long) && rVal instanceof Double rd) {
                    long lv = ((Number) lVal).longValue();
                    double b = rd;
                    if (Double.isFinite(b) && lv >= -(1L << 53) && lv <= (1L << 53)) {
                        double a = (double) lv;
                        int cmp = a < b ? -1 : (a > b ? 1 : 0);
                        return applyComparison(cmp, relationalOperator);
                    }
                } else if (lVal instanceof Double ld && (rVal instanceof Integer || rVal instanceof Long)) {
                    long rv = ((Number) rVal).longValue();
                    double a = ld;
                    if (Double.isFinite(a) && rv >= -(1L << 53) && rv <= (1L << 53)) {
                        double b = (double) rv;
                        int cmp = a < b ? -1 : (a > b ? 1 : 0);
                        return applyComparison(cmp, relationalOperator);
                    }
                } else if (lVal instanceof String ls && rVal instanceof String rs) {
                    return applyComparison(ls.compareTo(rs), relationalOperator);
                }
                break;
            }
                default -> {
                }
            }
        }

        ValueNode l = left;
        ValueNode r = right;

        if (left.isPathNode()) {
            l = left.asPathNode().evaluate(ctx);
        }
        if (right.isPathNode()) {
            r = right.asPathNode().evaluate(ctx);
        }
        if (evaluator != null) {
            return evaluator.evaluate(l, r, ctx);
        }
        return false;
    }
}