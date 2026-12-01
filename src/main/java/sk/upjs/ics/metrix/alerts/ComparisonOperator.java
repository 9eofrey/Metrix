package sk.upjs.ics.metrix.alerts;

public enum ComparisonOperator {
    GT(">"),
    GTE(">="),
    LT("<"),
    LTE("<=");

    private final String symbol;

    ComparisonOperator(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }

    public boolean evaluate(double actual, double threshold) {
        return switch (this) {
            case GT  -> actual > threshold;
            case GTE -> actual >= threshold;
            case LT  -> actual < threshold;
            case LTE -> actual <= threshold;
        };
    }
}