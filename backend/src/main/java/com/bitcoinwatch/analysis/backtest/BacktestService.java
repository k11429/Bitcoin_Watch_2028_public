package com.bitcoinwatch.analysis.backtest;

import com.bitcoinwatch.watchlist.WatchlistStore;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** A single bounded worker and eight account-owned results; collection never creates an unbounded queue. */
@Service
public class BacktestService {
    public record Job(UUID id,String status,Instant requestedAt,BacktestEngine.Request request,BacktestEngine.Report result,String error,
            Long accountId,AltBacktestHistoryService.Progress history){
        public Job(UUID id,String status,Instant requestedAt,BacktestEngine.Request request,BacktestEngine.Report result,String error){
            this(id,status,requestedAt,request,result,error,null,null);
        }
    }
    private final BacktestDataStore data;
    private final BacktestEngine engine;
    private final Clock clock;
    private final AltBacktestHistoryService histories;
    private final WatchlistStore watchlist;
    private final ExecutorService executor=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"market-backtest");t.setDaemon(true);return t;});
    private final Map<UUID,Job> jobs=new LinkedHashMap<>();
    private UUID running;

    public BacktestService(BacktestDataStore data,BacktestEngine engine,Clock marketDataClock){this(data,engine,marketDataClock,null,null);}
    @Autowired
    public BacktestService(BacktestDataStore data,BacktestEngine engine,Clock marketDataClock,
            AltBacktestHistoryService histories,WatchlistStore watchlist){
        this.data=data;this.engine=engine;this.clock=marketDataClock;this.histories=histories;this.watchlist=watchlist;
    }
    public synchronized Job start(BacktestEngine.Request request){return start(request,null);}
    public synchronized Job start(BacktestEngine.Request request,Long owner){
        Instant at=clock.instant();request.validate(at);requireMembership(request,owner);
        if(request.isAlt())histories.validateRequest(request,at);
        if(running!=null){
            var active=jobs.get(running);
            if(Objects.equals(active.accountId(),owner)&&active.request().equals(request))return active;
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"다른 과거 비교가 진행 중이에요. 완료 후 다시 실행해 주세요.");
        }
        while(jobs.size()>=8)jobs.remove(jobs.keySet().iterator().next());
        UUID id=UUID.randomUUID();var job=new Job(id,request.isAlt()?"COLLECTING":"RUNNING",at,request,null,null,owner,null);
        jobs.put(id,job);running=id;
        try{executor.submit(()->execute(job));}
        catch(RejectedExecutionException stopped){jobs.remove(id);running=null;throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"과거 비교 실행기가 종료됐어요.");}
        return job;
    }
    private void execute(Job job){
        try{
            requireMembership(job.request(),job.accountId());
            BacktestEngine.Report result;
            if(job.request().isAlt()){
                var prepared=histories.prepare(job.request(),job.requestedAt(),progress->progress(job.id(),progress));
                if(!"READY".equals(prepared.progress().status())){
                    finish(new Job(job.id(),"FAILED",job.requestedAt(),job.request(),null,
                            "과거 자료 준비가 완료되지 않았어요. 수집 상태와 안내를 확인한 뒤 다시 실행하면 저장한 범위부터 이어서 확인해요.",
                            job.accountId(),prepared.progress()));
                    return;
                }
                // Membership and snapshot time are checked again after potentially long collection.
                requireMembership(job.request(),job.accountId());
                markRunning(job.id(),prepared.progress());
                result=engine.run(job.request(),prepared.series(),prepared.asOf());
            }else{
                // Preserve the BTC snapshot and original source path byte-for-byte.
                result=engine.run(job.request(),data.load(job.request(),job.requestedAt()),job.requestedAt());
            }
            finish(new Job(job.id(),"COMPLETED",job.requestedAt(),job.request(),result,null,job.accountId(),history(job.id())));
        }catch(Exception e){
            finish(new Job(job.id(),"FAILED",job.requestedAt(),job.request(),null,
                    "과거 비교를 완료하지 못했어요. 관심종목 등록 상태·자료·조회 기간을 확인해 주세요.",job.accountId(),history(job.id())));
        }
    }
    private synchronized void progress(UUID id,AltBacktestHistoryService.Progress progress){
        var job=jobs.get(id);
        if(job!=null&&Objects.equals(running,id))jobs.put(id,new Job(id,"COLLECTING",job.requestedAt(),job.request(),null,null,job.accountId(),progress));
    }
    private synchronized void markRunning(UUID id,AltBacktestHistoryService.Progress progress){
        var job=jobs.get(id);
        if(job!=null)jobs.put(id,new Job(id,"RUNNING",job.requestedAt(),job.request(),null,null,job.accountId(),progress));
    }
    private synchronized AltBacktestHistoryService.Progress history(UUID id){var job=jobs.get(id);return job==null?null:job.history();}
    private synchronized void finish(Job job){jobs.put(job.id(),job);if(Objects.equals(running,job.id()))running=null;}
    /** Internal/legacy BTC test inspection; HTTP handlers always use the owner-checked overload. */
    synchronized Job get(UUID id){return find(id);}
    public synchronized Job get(UUID id,Long owner){
        var job=find(id);
        if(!Objects.equals(job.accountId(),owner))throw missing();
        requireMembership(job.request(),owner);
        return job;
    }
    private Job find(UUID id){var job=jobs.get(id);if(job==null)throw missing();return job;}
    private ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"결과가 없거나 이 계정에서 확인할 수 없어요. 다시 실행해 주세요.");}
    private void requireMembership(BacktestEngine.Request request,Long owner){
        if(!request.isAlt())return;
        if(owner==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if(watchlist==null||histories==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"알트 과거 자료 준비 기능을 확인하지 못했어요.");
        if(watchlist.list(owner).stream().noneMatch(e->e.provider().equals(request.provider())&&e.symbol().equals(request.symbol())))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"내 관심목록에 등록된 종목만 과거 비교할 수 있어요.");
    }
    @PreDestroy public void close(){executor.shutdownNow();}
}
