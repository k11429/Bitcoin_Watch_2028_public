package com.bitcoinwatch.analysis;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

@Component
public class TechnicalIndicatorEngine {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    public TechnicalIndicators calculate(List<PriceBar> bars) {
        if (bars == null || bars.isEmpty()) {
            return new TechnicalIndicators(
                    null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null
            );
        }
        List<BigDecimal> closes = bars.stream().map(PriceBar::close).toList();
        List<BigDecimal> volumes = bars.stream().map(PriceBar::volume).toList();
        List<BigDecimal> ema12 = emaSeries(closes, 12);
        List<BigDecimal> ema26 = emaSeries(closes, 26);
        List<BigDecimal> macdSeries = alignedDifference(ema12, ema26);
        List<BigDecimal> compactMacd = macdSeries.stream().filter(value -> value != null).toList();
        List<BigDecimal> macdSignalSeries = emaSeries(compactMacd, 9);

        BigDecimal macd = lastNonNull(macdSeries);
        BigDecimal macdSignal = lastNonNull(macdSignalSeries);
        BigDecimal middle = sma(closes, 20);
        BigDecimal deviation = standardDeviation(closes, 20);

        return new TechnicalIndicators(
                normalize(sma(closes, 20)),
                normalize(sma(closes, 60)),
                normalize(sma(closes, 120)),
                normalize(sma(closes, 200)),
                normalize(lastNonNull(emaSeries(closes, 20))),
                normalize(lastNonNull(emaSeries(closes, 50))),
                normalize(rsi(closes, 14)),
                normalize(macd),
                normalize(macdSignal),
                normalize(macd == null || macdSignal == null ? null : macd.subtract(macdSignal, MC)),
                normalize(atr(bars, 14)),
                normalize(middle),
                normalize(middle == null || deviation == null
                        ? null : middle.add(deviation.multiply(BigDecimal.TWO, MC), MC)),
                normalize(middle == null || deviation == null
                        ? null : middle.subtract(deviation.multiply(BigDecimal.TWO, MC), MC)),
                normalize(volumes.getLast()),
                normalize(sma(volumes, 20))
        );
    }

    private static BigDecimal sma(List<BigDecimal> values, int period) {
        if (values.size() < period) {
            return null;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (int index = values.size() - period; index < values.size(); index++) {
            sum = sum.add(values.get(index), MC);
        }
        return sum.divide(BigDecimal.valueOf(period), MC);
    }

    private static List<BigDecimal> emaSeries(List<BigDecimal> values, int period) {
        List<BigDecimal> result = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            result.add(null);
        }
        if (values.size() < period) {
            return result;
        }
        BigDecimal seed = BigDecimal.ZERO;
        for (int index = 0; index < period; index++) {
            seed = seed.add(values.get(index), MC);
        }
        BigDecimal previous = seed.divide(BigDecimal.valueOf(period), MC);
        result.set(period - 1, previous);
        BigDecimal multiplier = BigDecimal.TWO.divide(BigDecimal.valueOf(period + 1L), MC);
        for (int index = period; index < values.size(); index++) {
            previous = values.get(index).subtract(previous, MC).multiply(multiplier, MC).add(previous, MC);
            result.set(index, previous);
        }
        return result;
    }

    private static List<BigDecimal> alignedDifference(List<BigDecimal> left, List<BigDecimal> right) {
        List<BigDecimal> result = new ArrayList<>(left.size());
        for (int index = 0; index < left.size(); index++) {
            BigDecimal leftValue = left.get(index);
            BigDecimal rightValue = right.get(index);
            result.add(leftValue == null || rightValue == null ? null : leftValue.subtract(rightValue, MC));
        }
        return result;
    }

    private static BigDecimal rsi(List<BigDecimal> closes, int period) {
        if (closes.size() <= period) {
            return null;
        }
        BigDecimal gains = BigDecimal.ZERO;
        BigDecimal losses = BigDecimal.ZERO;
        for (int index = 1; index <= period; index++) {
            BigDecimal change = closes.get(index).subtract(closes.get(index - 1), MC);
            if (change.signum() >= 0) {
                gains = gains.add(change, MC);
            } else {
                losses = losses.add(change.abs(), MC);
            }
        }
        BigDecimal divisor = BigDecimal.valueOf(period);
        BigDecimal averageGain = gains.divide(divisor, MC);
        BigDecimal averageLoss = losses.divide(divisor, MC);
        for (int index = period + 1; index < closes.size(); index++) {
            BigDecimal change = closes.get(index).subtract(closes.get(index - 1), MC);
            BigDecimal gain = change.signum() > 0 ? change : BigDecimal.ZERO;
            BigDecimal loss = change.signum() < 0 ? change.abs() : BigDecimal.ZERO;
            averageGain = averageGain.multiply(BigDecimal.valueOf(period - 1L), MC)
                    .add(gain, MC).divide(divisor, MC);
            averageLoss = averageLoss.multiply(BigDecimal.valueOf(period - 1L), MC)
                    .add(loss, MC).divide(divisor, MC);
        }
        if (averageLoss.signum() == 0) {
            return averageGain.signum() == 0 ? BigDecimal.ZERO : ONE_HUNDRED;
        }
        BigDecimal relativeStrength = averageGain.divide(averageLoss, MC);
        return ONE_HUNDRED.subtract(
                ONE_HUNDRED.divide(BigDecimal.ONE.add(relativeStrength, MC), MC), MC);
    }

    private static BigDecimal atr(List<PriceBar> bars, int period) {
        if (bars.size() < period) {
            return null;
        }
        List<BigDecimal> trueRanges = new ArrayList<>(bars.size());
        for (int index = 0; index < bars.size(); index++) {
            PriceBar current = bars.get(index);
            BigDecimal range = current.high().subtract(current.low(), MC);
            if (index > 0) {
                BigDecimal previousClose = bars.get(index - 1).close();
                range = range.max(current.high().subtract(previousClose, MC).abs())
                        .max(current.low().subtract(previousClose, MC).abs());
            }
            trueRanges.add(range);
        }
        BigDecimal value = BigDecimal.ZERO;
        for (int index = 0; index < period; index++) {
            value = value.add(trueRanges.get(index), MC);
        }
        BigDecimal divisor = BigDecimal.valueOf(period);
        value = value.divide(divisor, MC);
        for (int index = period; index < trueRanges.size(); index++) {
            value = value.multiply(BigDecimal.valueOf(period - 1L), MC)
                    .add(trueRanges.get(index), MC).divide(divisor, MC);
        }
        return value;
    }

    private static BigDecimal standardDeviation(List<BigDecimal> values, int period) {
        BigDecimal mean = sma(values, period);
        if (mean == null) {
            return null;
        }
        BigDecimal variance = BigDecimal.ZERO;
        for (int index = values.size() - period; index < values.size(); index++) {
            BigDecimal difference = values.get(index).subtract(mean, MC);
            variance = variance.add(difference.multiply(difference, MC), MC);
        }
        variance = variance.divide(BigDecimal.valueOf(period), MC);
        return variance.sqrt(MC);
    }

    private static BigDecimal lastNonNull(List<BigDecimal> values) {
        for (int index = values.size() - 1; index >= 0; index--) {
            if (values.get(index) != null) {
                return values.get(index);
            }
        }
        return null;
    }

    private static BigDecimal normalize(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal rounded = value.setScale(12, RoundingMode.HALF_UP).stripTrailingZeros();
        return rounded.scale() < 0 ? rounded.setScale(0) : rounded;
    }
}
