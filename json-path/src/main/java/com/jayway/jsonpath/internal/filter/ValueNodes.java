package com.jayway.jsonpath.internal.filter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.JsonPathException;
import com.jayway.jsonpath.Option;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.Predicate;
import com.jayway.jsonpath.internal.Path;
import com.jayway.jsonpath.internal.Utils;
import com.jayway.jsonpath.internal.path.CompiledPath;
import com.jayway.jsonpath.internal.path.PathCompiler;
import com.jayway.jsonpath.internal.path.PredicateContextImpl;
import com.jayway.jsonpath.spi.json.JsonProvider;
import net.minidev.json.parser.JSONParser;
import net.minidev.json.parser.ParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Moved these nodes out of the ValueNode abstract class.
 * This is to avoid this possible issue:
 *
 * Classes that refer to their own subclasses in their static initializers or in static fields.
 * Such references can cause JVM-level deadlocks in multithreaded environment, when
 * one thread tries to load superclass and another thread tries to load subclass at the same time.
 */
public interface ValueNodes {

    NullNode NULL_NODE = new NullNode();
    BooleanNode TRUE = new BooleanNode(true);
    BooleanNode FALSE = new BooleanNode(false);
    UndefinedNode UNDEFINED = new UndefinedNode();

    //----------------------------------------------------
    //
    // ValueNode Implementations
    //
    //----------------------------------------------------
    class PatternNode extends ValueNode {
        private final String pattern;
        private final Pattern compiledPattern;
        private final String flags;

        PatternNode(CharSequence charSequence) {
            String tmp = charSequence.toString();
            int begin = tmp.indexOf('/');
            int end = tmp.lastIndexOf('/');
            this.pattern = tmp.substring(begin + 1, end);
            int flagsIndex = end + 1;
            this.flags = tmp.length() > flagsIndex ? tmp.substring(flagsIndex) : "";
            this.compiledPattern = Pattern.compile(pattern, PatternFlag.parseFlags(flags.toCharArray()));
        }

        PatternNode(Pattern pattern) {
            this.pattern = pattern.pattern();
            this.compiledPattern = pattern;
            this.flags = PatternFlag.parseFlags(pattern.flags());
        }


        Pattern getCompiledPattern() {
            return compiledPattern;
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return Void.TYPE;
        }

        public boolean isPatternNode() {
            return true;
        }

        public PatternNode asPatternNode() {
            return this;
        }

        @Override
        public String toString() {

            if(!pattern.startsWith("/")){
                return "/" + pattern + "/" + flags;
            } else {
                return pattern;
            }
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PatternNode that)) return false;

            return Objects.equals(compiledPattern, that.compiledPattern);
        }
    }

    class JsonNode extends ValueNode {
        private final Object json;
        private final boolean parsed;
        private volatile Object cachedParsed;
        private volatile ValueNode cachedValueListNode;

        JsonNode(CharSequence charSequence) {
            json = charSequence.toString();
            parsed = false;
        }

        JsonNode(Object parsedJson) {
            json = parsedJson;
            parsed = true;
            cachedParsed = parsedJson;
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            Object p = parse(ctx);
            if (p instanceof List) return List.class;
            else if (p instanceof Map) return Map.class;
            else if (p instanceof Number) return Number.class;
            else if (p instanceof String) return String.class;
            else if (p instanceof Boolean) return Boolean.class;
            else return Void.class;
        }

        public boolean isJsonNode() {
            return true;
        }

        public JsonNode asJsonNode() {
            return this;
        }

        public ValueNode asValueListNode(Predicate.PredicateContext ctx){
            ValueNode cached = cachedValueListNode;
            if (cached != null) {
                return cached;
            }
            Object p = parse(ctx);
            ValueNode result = (p instanceof List<?> list)
                    ? new ValueListNode(Collections.unmodifiableList(list))
                    : UNDEFINED;
            if (!parsed) {
                cachedValueListNode = result;
            }
            return result;
        }

        public Object parse(Predicate.PredicateContext ctx){
            if (parsed) {
                return json;
            }
            Object cached = cachedParsed;
            if (cached != null) {
                return cached;
            }
            try {
                Object parsedObj = new JSONParser(JSONParser.MODE_PERMISSIVE).parse(json.toString());
                cachedParsed = parsedObj;
                return parsedObj;
            } catch (ParseException e) {
                throw new IllegalArgumentException(e);
            }
        }

        public boolean isParsed() {
            return parsed;
        }

        public Object getJson() {
            return json;
        }

        public boolean isArray(Predicate.PredicateContext ctx) {
            return parse(ctx) instanceof List;
        }

        public boolean isMap(Predicate.PredicateContext ctx) {
            return parse(ctx) instanceof Map;
        }

        public int length(Predicate.PredicateContext ctx) {
            Object p = parse(ctx);
            return (p instanceof List<?> list) ? list.size() : -1;
        }

        public boolean isEmpty(Predicate.PredicateContext ctx) {
            Object p = parse(ctx);
            if (p instanceof Collection<?> c) return c.isEmpty();
            if (p instanceof Map<?, ?> m) return m.isEmpty();
            if (p instanceof String s) return s.isEmpty();
            return true;
        }

        @Override
        public String toString() {
            return json.toString();
        }

        public boolean equals(JsonNode jsonNode, Predicate.PredicateContext ctx) {
            if (this == jsonNode) return true;
            return Objects.equals(parse(ctx), jsonNode.parse(ctx));
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof JsonNode jsonNode)) return false;

            return Objects.equals(json, jsonNode.json);
        }
    }

    class StringNode extends ValueNode {
        private final String string;
        private boolean useSingleQuote = true;

        StringNode(CharSequence charSequence, boolean escape) {
            if (escape && charSequence.length() > 1) {
                char open = charSequence.charAt(0);
                char close = charSequence.charAt(charSequence.length()-1);
                if (open == '\'' && close == '\'') {
                    charSequence = charSequence.subSequence(1, charSequence.length()-1);
                } else if (open == '"' && close == '"') {
                    charSequence = charSequence.subSequence(1, charSequence.length()-1);
                    useSingleQuote = false;
                }
                string = Utils.unescape(charSequence.toString());
            } else {
                string = charSequence.toString();
            }
        }

        @Override
        public NumberNode asNumberNode() {
            BigDecimal number;
            try {
                number = new BigDecimal(string);
            } catch (NumberFormatException nfe){
                return NumberNode.NAN;
            }
            return new NumberNode(number);
        }

        public String getString() {
            return string;
        }

        public int length(){
            return string.length();
        }

        public boolean isEmpty(){
            return string.isEmpty();
        }

        public boolean contains(String str) {
            return string.contains(str);
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return String.class;
        }

        public boolean isStringNode() {
            return true;
        }

        public StringNode asStringNode() {
            return this;
        }

        @Override
        public String toString() {
            String quote = useSingleQuote ? "'" : "\"";
            return quote + Utils.escape(string, true) + quote;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o instanceof StringNode that) {
                return Objects.equals(string, that.string);
            }
            if (o instanceof NumberNode nn) {
                return Objects.equals(string, nn.asStringNode().getString());
            }
            return false;
        }
    }

    class NumberNode extends ValueNode {

        public static final NumberNode NAN = new NumberNode((BigDecimal) null);
        private static final long MAX_EXACT_DOUBLE_LONG = 1L << 53;

        private final BigDecimal number;
        private final double doubleValue;
        private final boolean exactDouble;
        private final long longValue;
        private final boolean exactLong;

        NumberNode(BigDecimal number) {
            this.number = number;
            if (number != null) {
                double dv = number.doubleValue();
                this.doubleValue = dv;
                this.exactDouble = Double.isFinite(dv) && BigDecimal.valueOf(dv).compareTo(number) == 0;
                long lv = 0L;
                boolean el = false;
                if (number.scale() <= 0 || number.stripTrailingZeros().scale() <= 0) {
                    try {
                        lv = number.longValueExact();
                        el = true;
                    } catch (ArithmeticException ignore) {
                    }
                }
                this.longValue = lv;
                this.exactLong = el;
            } else {
                this.doubleValue = Double.NaN;
                this.exactDouble = false;
                this.longValue = 0L;
                this.exactLong = false;
            }
        }

        NumberNode(CharSequence num) {
            this(new BigDecimal(num.toString()));
        }

        static NumberNode of(Number n) {
            if (n instanceof BigDecimal bd) {
                return new NumberNode(bd);
            } else if (n instanceof Integer i) {
                return new NumberNode(BigDecimal.valueOf(i.longValue()));
            } else if (n instanceof Long l) {
                return new NumberNode(BigDecimal.valueOf(l));
            } else if (n instanceof Double d) {
                return new NumberNode(BigDecimal.valueOf(d));
            } else if (n instanceof Short s) {
                return new NumberNode(BigDecimal.valueOf(s.longValue()));
            } else if (n instanceof Byte b) {
                return new NumberNode(BigDecimal.valueOf(b.longValue()));
            } else if (n instanceof BigInteger bi) {
                return new NumberNode(new BigDecimal(bi));
            } else {
                return new NumberNode(n.toString());
            }
        }

        /**
         * Zero-allocation exact comparison of a JSON {@link Number} value against this {@code NumberNode}.
         * Returns {@code < 0} if {@code left < this}, {@code 0} if equal, {@code > 0} if {@code left > this}.
         */
        int compareLeftNumberToThis(Number left) {
            if (left instanceof Double d) {
                double v = d;
                if (exactDouble && Double.isFinite(v)) {
                    if (v < doubleValue) return -1;
                    if (v > doubleValue) return 1;
                    return 0;
                }
                return BigDecimal.valueOf(v).compareTo(number);
            } else if (left instanceof Integer i) {
                long lv = i.longValue();
                if (exactLong) {
                    return Long.compare(lv, longValue);
                }
                if (exactDouble) {
                    double dv = (double) lv;
                    if (dv < doubleValue) return -1;
                    if (dv > doubleValue) return 1;
                    return 0;
                }
                return BigDecimal.valueOf(lv).compareTo(number);
            } else if (left instanceof Long l) {
                long lv = l;
                if (exactLong) {
                    return Long.compare(lv, longValue);
                }
                if (exactDouble && lv >= -MAX_EXACT_DOUBLE_LONG && lv <= MAX_EXACT_DOUBLE_LONG) {
                    double dv = (double) lv;
                    if (dv < doubleValue) return -1;
                    if (dv > doubleValue) return 1;
                    return 0;
                }
                return BigDecimal.valueOf(lv).compareTo(number);
            } else if (left instanceof Short || left instanceof Byte) {
                long lv = left.longValue();
                if (exactLong) {
                    return Long.compare(lv, longValue);
                }
                if (exactDouble) {
                    double dv = (double) lv;
                    if (dv < doubleValue) return -1;
                    if (dv > doubleValue) return 1;
                    return 0;
                }
                return BigDecimal.valueOf(lv).compareTo(number);
            } else if (left instanceof BigDecimal bd) {
                return bd.compareTo(number);
            } else if (left instanceof BigInteger bi) {
                return new BigDecimal(bi).compareTo(number);
            } else {
                return new BigDecimal(left.toString()).compareTo(number);
            }
        }

        @Override
        public StringNode asStringNode() {
            return new StringNode(number.toString(), false);
        }

        public BigDecimal getNumber() {
            return number;
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return Number.class;
        }

        public boolean isNumberNode() {
            return true;
        }

        public NumberNode asNumberNode() {
            return this;
        }

        @Override
        public String toString() {
            return number.toString();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o instanceof NumberNode that) {
                if (that == NumberNode.NAN || this == NumberNode.NAN) {
                    return false;
                }
                if (this.exactLong && that.exactLong) {
                    return this.longValue == that.longValue;
                }
                if (this.exactDouble && that.exactDouble) {
                    return this.doubleValue == that.doubleValue;
                }
                return number.compareTo(that.number) == 0;
            }
            if (o instanceof StringNode sn) {
                NumberNode that = sn.asNumberNode();
                if (that == NumberNode.NAN) {
                    return false;
                }
                return number.compareTo(that.number) == 0;
            }
            return false;
        }
    }

    //workaround for issue: https://github.com/json-path/JsonPath/issues/613
    class OffsetDateTimeNode extends ValueNode {

        private final OffsetDateTime dateTime;


        OffsetDateTimeNode(OffsetDateTime dateTime) {
            this.dateTime = dateTime;
        }

        OffsetDateTimeNode(CharSequence date) {
            dateTime = OffsetDateTime.parse(date);
        }

        @Override
        public StringNode asStringNode() {
            return new StringNode(dateTime.toString(), false);
        }

        public OffsetDateTime getDate() {
            return dateTime;
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return OffsetDateTimeNode.class;
        }

        public boolean isOffsetDateTimeNode() {
            return true;
        }

        public OffsetDateTimeNode asOffsetDateTimeNode() {
            return this;
        }

        @Override
        public String toString() {
            return dateTime.toString();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof OffsetDateTimeNode) && !(o instanceof StringNode)) return false;
            OffsetDateTimeNode that = ((ValueNode) o).asOffsetDateTimeNode();
            return dateTime.compareTo(that.dateTime) == 0;
        }
    }



    class BooleanNode extends ValueNode {
        private final boolean value;

        private BooleanNode(boolean boolValue) {
            value = boolValue;
        }

        private BooleanNode(CharSequence boolValue) {
            value = Boolean.parseBoolean(boolValue.toString());
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return Boolean.class;
        }

        public boolean isBooleanNode() {
            return true;
        }

        public BooleanNode asBooleanNode() {
            return this;
        }

        public boolean getBoolean() {
            return value;
        }

        @Override
        public String toString() {
            return Boolean.toString(value);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof BooleanNode that)) return false;

            return value == that.value;
        }
    }





    class ClassNode extends ValueNode {
        private final Class clazz;

        ClassNode(Class clazz) {
            this.clazz = clazz;
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return Class.class;
        }

        public boolean isClassNode() {
            return true;
        }

        public ClassNode asClassNode() {
            return this;
        }

        public Class getClazz() {
            return clazz;
        }

        @Override
        public String toString() {
            return clazz.getName();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ClassNode that)) return false;

            return Objects.equals(clazz, that.clazz);
        }
    }

    class NullNode extends ValueNode {

        private NullNode() {}

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return Void.class;
        }

        @Override
        public boolean isNullNode() {
            return true;
        }

        @Override
        public NullNode asNullNode() {
            return this;
        }

        @Override
        public String toString() {
            return "null";
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof NullNode;
        }
    }

    class UndefinedNode extends ValueNode {

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return Void.class;
        }

        public UndefinedNode asUndefinedNode() {
            return this;
        }

        public boolean isUndefinedNode() {
            return true;
        }

        @Override
        public boolean equals(Object o) {
            return false;
        }
    }

    class PredicateNode extends ValueNode {

        private final Predicate predicate;

        public PredicateNode(Predicate predicate) {
            this.predicate = predicate;
        }

        public Predicate getPredicate() {
            return predicate;
        }

        public PredicateNode asPredicateNode() {
            return this;
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return Void.class;
        }

        public boolean isPredicateNode() {
            return true;
        }

        @Override
        public boolean equals(Object o) {
            return false;
        }

        @Override
        public String toString() {
            return predicate.toString();
        }
    }

    class ValueListNode extends ValueNode implements Iterable<ValueNode> {

        private final List<ValueNode> nodes;
        private final Set<String> allStringsSet;

        public ValueListNode(Collection<?> values) {
            List<ValueNode> list = new ArrayList<>(values.size());
            boolean onlyStrings = true;
            for (Object value : values) {
                ValueNode vn = toValueNode(value);
                list.add(vn);
                if (!(vn instanceof StringNode)) {
                    onlyStrings = false;
                }
            }
            this.nodes = list;
            if (onlyStrings && !list.isEmpty()) {
                Set<String> set = HashSet.newHashSet(list.size());
                for (ValueNode vn : list) {
                    set.add(((StringNode) vn).getString());
                }
                this.allStringsSet = set;
            } else {
                this.allStringsSet = null;
            }
        }

        Set<String> getAllStringsSet() {
            return allStringsSet;
        }

        public boolean contains(ValueNode node){
            if (allStringsSet != null && node instanceof StringNode sn) {
                return allStringsSet.contains(sn.getString());
            }
            return nodes.contains(node);
        }

        public boolean subsetof(ValueListNode right) {
            for (int i = 0, size = nodes.size(); i < size; i++) {
                if (!right.contains(nodes.get(i))) {
                    return false;
                }
            }
            return true;
        }

        public List<ValueNode> getNodes() {
            return Collections.unmodifiableList(nodes);
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return List.class;
        }

        public boolean isValueListNode() {
            return true;
        }

        public ValueListNode asValueListNode() {
            return this;
        }

        @Override
        public String toString() {
            return "[" + Utils.join(",", nodes) + "]";
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ValueListNode that)) return false;

            return nodes.equals(that.nodes);
        }

        @Override
        public Iterator<ValueNode> iterator() {
            return nodes.iterator();
        }
    }

    class PathNode extends ValueNode {

        private static final Logger logger = LoggerFactory.getLogger(PathNode.class);

        private final Path path;
        private final boolean existsCheck;
        private final boolean shouldExist;

        PathNode(Path path) {
            this(path, false, false);
        }

        PathNode(CharSequence charSequence, boolean existsCheck, boolean shouldExist) {
            this(PathCompiler.compile(charSequence.toString()), existsCheck, shouldExist);
        }

        PathNode(Path path, boolean existsCheck, boolean shouldExist) {
            this.path = path;
            this.existsCheck = existsCheck;
            this.shouldExist = shouldExist;
            if (logger.isTraceEnabled()) {
                logger.trace("PathNode {} existsCheck: {}", path, existsCheck);
            }
        }

        public Path getPath() {
            return path;
        }

        public boolean isExistsCheck() {
            return existsCheck;
        }

        public boolean shouldExists() {
            return shouldExist;
        }

        @Override
        public Class<?> type(Predicate.PredicateContext ctx) {
            return Void.class;
        }

        public boolean isPathNode() {
            return true;
        }

        public PathNode asPathNode() {
            return this;
        }

        public PathNode asExistsCheck(boolean shouldExist) {
            return new PathNode(path, true, shouldExist);
        }

        @Override
        public String toString() {
            return existsCheck && !shouldExist ? Utils.concat("!", path.toString()) : path.toString();
        }

        public ValueNode evaluate(Predicate.PredicateContext ctx) {
            if (isExistsCheck()) {
                if (path instanceof CompiledPath cp && cp.isFastDefinite()) {
                    return cp.evaluateDefiniteExists(ctx.item(), ctx.configuration().jsonProvider()) ? TRUE : FALSE;
                }
                try {
                    Configuration c = Configuration.builder().jsonProvider(ctx.configuration().jsonProvider()).options(Option.REQUIRE_PROPERTIES).build();
                    Object result = path instanceof CompiledPath cp
                            ? cp.evaluate(ctx.item(), ctx.root(), c, false, false).getValue(false)
                            : path.evaluate(ctx.item(), ctx.root(), c).getValue(false);
                    return result == JsonProvider.UNDEFINED ? FALSE : TRUE;
                } catch (PathNotFoundException e) {
                    return FALSE;
                }
            } else {
                try {
                    Object res;
                    if (ctx instanceof PredicateContextImpl ctxi) {
                        // Uses cache for document ($) queries and zero-exception fast path for definite paths
                        res = ctxi.evaluateOrUndefined(path);
                        if (res == CompiledPath.NOT_FOUND) {
                            return UNDEFINED;
                        }
                    } else {
                        Object doc = path.isRootPath() ? ctx.root() : ctx.item();
                        Configuration cfg = ctx.configuration();
                        if (!cfg.hasEvaluationListeners() && path instanceof CompiledPath cp && cp.isFastDefinite()) {
                            res = cp.evaluateDefiniteFast(doc, cfg, true, true);
                            if (res == CompiledPath.NOT_FOUND) {
                                if (cfg.containsOption(Option.SUPPRESS_EXCEPTIONS)) {
                                    res = null;
                                } else {
                                    return UNDEFINED;
                                }
                            }
                        } else {
                            res = path.evaluate(doc, ctx.root(), cfg).getValue();
                        }
                    }
                    JsonProvider jp = ctx.configuration().jsonProvider();
                    res = jp.unwrap(res);

                    if (res instanceof String s) return ValueNode.createStringNode(s, false);
                    else if (res instanceof Number n) return ValueNode.createNumberNode(n);
                    else if (res instanceof Boolean b) return b ? TRUE : FALSE;
                    else if (res == null) return NULL_NODE;
                    else if (res instanceof OffsetDateTime odt) return ValueNode.createOffsetDateTimeNode(odt); //workaround for issue: https://github.com/json-path/JsonPath/issues/613
                    else if (jp.isArray(res)) return ValueNode.createJsonNode(ctx.configuration().mappingProvider().map(res, List.class, ctx.configuration()));
                    else if (jp.isMap(res)) return ValueNode.createJsonNode(ctx.configuration().mappingProvider().map(res, Map.class, ctx.configuration()));
                    else throw new JsonPathException("Could not convert " + res.getClass().toString() + ":" + res.toString() + " to a ValueNode");
                } catch (PathNotFoundException e) {
                    return UNDEFINED;
                }
            }
        }
    }
}
