package com.jayway.jsonpath.internal.filter;

import com.jayway.jsonpath.InvalidPathException;

import java.util.Locale;

public enum RelationalOperator {

    GTE(">="),
    LTE("<="),
    EQ("=="),

    /**
     * Type safe equals
     */
    TSEQ("==="),
    NE("!="),

    /**
     * Type safe not equals
     */
    TSNE("!=="),
    LT("<"),
    GT(">"),
    REGEX("=~"),
    NIN("NIN"),
    IN("IN"),
    CONTAINS("CONTAINS"),
    ALL("ALL"),
    SIZE("SIZE"),
    EXISTS("EXISTS"),
    TYPE("TYPE"),
    MATCHES("MATCHES"),
    EMPTY("EMPTY"),
    SUBSETOF("SUBSETOF"),
    ANYOF("ANYOF"),
    NONEOF("NONEOF");

    private final String operatorString;

    RelationalOperator(String operatorString) {
        this.operatorString = operatorString;
    }

    public static RelationalOperator fromString(String operatorString) {
        return switch (operatorString) {
            case "==" -> EQ;
            case "!=" -> NE;
            case "<" -> LT;
            case "<=" -> LTE;
            case ">" -> GT;
            case ">=" -> GTE;
            case "=~" -> REGEX;
            case "===" -> TSEQ;
            case "!==" -> TSNE;
            default -> switch (operatorString.toUpperCase(Locale.ROOT)) {
                case "IN" -> IN;
                case "NIN" -> NIN;
                case "CONTAINS" -> CONTAINS;
                case "ALL" -> ALL;
                case "SIZE" -> SIZE;
                case "EXISTS" -> EXISTS;
                case "TYPE" -> TYPE;
                case "MATCHES" -> MATCHES;
                case "EMPTY" -> EMPTY;
                case "SUBSETOF" -> SUBSETOF;
                case "ANYOF" -> ANYOF;
                case "NONEOF" -> NONEOF;
                default -> throw new InvalidPathException("Filter operator " + operatorString + " is not supported!");
            };
        };
    }

    @Override
    public String toString() {
        return operatorString;
    }
}
