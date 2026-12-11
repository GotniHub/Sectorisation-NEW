package fr.sectoris.application;

import fr.sectoris.domain.Models.*;
import fr.sectoris.infrastructure.ScenarioRepository;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class OptimizationJobs {
    public record Job(String id,String status,Scenario result,String error){}
    private final ExecutorService executor=Executors.newSingleThreadExecutor();private final Map<String,Job> jobs=new ConcurrentHashMap<>();
    private final AtomicBoolean busy=new AtomicBoolean(false);private final Optimizer optimizer;private final ScenarioRepository repository;private final HierarchyService hierarchy;
    public OptimizationJobs(Optimizer optimizer,ScenarioRepository repository,HierarchyService hierarchy){this.optimizer=optimizer;this.repository=repository;this.hierarchy=hierarchy;}
    public Job start(OptimizationRequest request){return submit(()->optimizer.optimize(request));}
    public Job rebuild(Scenario scenario,HierarchyRequest request){return submit(()->hierarchy.rebuild(scenario,request));}
    private Job submit(Callable<Scenario> operation){if(!busy.compareAndSet(false,true))throw new IllegalStateException("Un calcul est déjà en cours. Attendez sa fin.");
        String id=UUID.randomUUID().toString();Job job=new Job(id,"RUNNING",null,null);jobs.put(id,job);
        if(jobs.size()>100)jobs.entrySet().removeIf(e->!e.getValue().status().equals("RUNNING"));
        executor.submit(()->{try{Scenario result=repository.save(operation.call());jobs.put(id,new Job(id,"COMPLETED",result,null));}
            catch(Exception e){jobs.put(id,new Job(id,"FAILED",null,e instanceof IllegalArgumentException?e.getMessage():"Le calcul a échoué. Consultez les journaux du backend."));org.slf4j.LoggerFactory.getLogger(getClass()).warn("Optimization failed",e);}
            finally{busy.set(false);}});return job;
    }
    public Job get(String id){Job job=jobs.get(id);if(job==null)throw new NoSuchElementException("Calcul introuvable.");return job;}
    public boolean busy(){return busy.get();}
    @PreDestroy public void close(){executor.shutdownNow();}
}
