package com.bitcoinwatch.analysis.backtest;

import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Explicit, offline verification against an archived report and its exact price input. No DB or network. */
public final class BacktestDiagnosticsReplay {
    public static void main(String[] args) throws Exception {
        var mapper=JsonMapper.builder().build();
        var expected=mapper.readValue(Files.readString(Path.of(args[0])),BacktestEngine.Report.class);
        var source=mapper.readValue(Files.readString(Path.of(args[1])),new TypeReference<Map<String,List<TimingEngine.Bar>>>(){});
        var actual=new BacktestEngine(new TimingEngine(new TechnicalIndicatorEngine()),new TrendStateEngine())
                .run(expected.request(),source,expected.asOf());
        var oldTree=mapper.valueToTree(expected);var newTree=mapper.valueToTree(actual);
        for(var tree:List.of(oldTree,newTree))for(var strategy:tree.get("strategies")) {
            ((ObjectNode)strategy).remove("analysis");
            for(var trade:strategy.get("trades"))((ObjectNode)trade).remove("analysis");
        }
        if(!oldTree.equals(newTree))throw new IllegalStateException("Existing results changed during diagnostics replay");
        Path output=Path.of(args[2]);Files.createDirectories(output.getParent());
        Files.writeString(output,mapper.writeValueAsString(actual));
        System.out.println(expected.request().provider()+" "+expected.request().timeframe()+": original report preserved; diagnostics saved");
    }
}
