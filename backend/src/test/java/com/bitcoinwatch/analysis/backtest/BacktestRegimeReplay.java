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

/** Offline additive-regime check preserving even the previous cost/trade diagnostics. */
public final class BacktestRegimeReplay {
    public static void main(String[] args) throws Exception {
        var mapper=JsonMapper.builder().build();
        var expected=mapper.readValue(Files.readString(Path.of(args[0])),BacktestEngine.Report.class);
        var source=mapper.readValue(Files.readString(Path.of(args[1])),new TypeReference<Map<String,List<TimingEngine.Bar>>>(){});
        var actual=new BacktestEngine(new TimingEngine(new TechnicalIndicatorEngine()),new TrendStateEngine()).run(expected.request(),source,expected.asOf());
        ObjectNode oldTree=mapper.valueToTree(expected),newTree=mapper.valueToTree(actual);
        oldTree.remove("regimeAnalysis");newTree.remove("regimeAnalysis");
        if(!oldTree.equals(newTree))throw new IllegalStateException("Existing report or diagnostics changed");
        if(expected.regimeAnalysis()!=null&&!expected.regimeAnalysis().equals(actual.regimeAnalysis()))
            throw new IllegalStateException("Existing regime analysis changed");
        if(args.length>2){
            Path output=Path.of(args[2]);Files.createDirectories(output.getParent());
            if(Files.exists(output))throw new IllegalStateException("Refusing to overwrite an archived result");
            Files.writeString(output,mapper.writeValueAsString(actual));
        }
        System.out.println(expected.request().provider()+" "+expected.request().timeframe()+": all existing fields preserved; regime analysis verified");
    }
}
