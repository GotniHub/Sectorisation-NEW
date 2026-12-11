package fr.sectoris.application;

import fr.sectoris.domain.Models.*;
import fr.sectoris.infrastructure.*;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class RepresentativeService {
    private final DataService data;private final Geography geo;private final RepresentativeRepository repository;
    public RepresentativeService(DataService data,Geography geo,RepresentativeRepository repository){this.data=data;this.geo=geo;this.repository=repository;}
    public List<Representative> all(){try{return repository.read(data.dataset().id()).orElseGet(data::representatives);}catch(Exception e){throw new IllegalStateException("Lecture de l'équipe impossible.",e);}}
    public synchronized Representative add(RepresentativeInput input)throws Exception {var team=new ArrayList<>(all());Representative rep=make(UUID.randomUUID().toString(),input,null);team.add(rep);validate(team);repository.save(data.dataset().id(),team);return rep;}
    public synchronized Representative edit(String id,RepresentativeInput input)throws Exception {var team=new ArrayList<>(all());int index=find(team,id);Representative rep=make(id,input,team.get(index));team.set(index,rep);validate(team);repository.save(data.dataset().id(),team);return rep;}
    public synchronized void delete(String id)throws Exception {var team=new ArrayList<>(all());team.remove(find(team,id));repository.save(data.dataset().id(),team);}
    private int find(List<Representative> team,String id){for(int i=0;i<team.size();i++)if(team.get(i).id().equals(id))return i;throw new NoSuchElementException("Commercial introuvable.");}
    public String region(String department){return DataService.dominant(data.dataset().clients().stream().filter(c->c.department().equals(department)).toList(),Client::adminRegion);}
    public Representative make(String id,RepresentativeInput input,Representative previous){
        if(input==null||input.name()==null||input.name().isBlank()||input.name().trim().length()>100)throw new IllegalArgumentException("Nom du commercial : 1 à 100 caractères.");
        String dep=ExcelImporter.department(input.department(),"");if(dep==null||!geo.contains(dep))throw new IllegalArgumentException("Choisissez un département du fond cartographique.");
        String region=region(dep);if(region.isBlank())region=input.region()==null?"":input.region().trim();
        if(region.isBlank())throw new IllegalArgumentException("La région du département doit être renseignée.");
        String name=input.name().trim();double[] point=geo.simulatedPoint(dep,name);var g=geo.departments().get(dep);
        Representative source=data.representatives().stream().filter(r->r.id().equals(id)).findFirst().orElse(previous);
        return new Representative(id,name,dep,region,point[0],point[1],"Adresse fictive — "+g.name()+" ("+dep+"), "+region,true,source==null?0:source.currentClients(),source==null?0:source.currentCa(),source==null?0:source.currentVisits());
    }
    public List<Representative> normalize(List<Representative> proposed){
        if(proposed==null)throw new IllegalArgumentException("L'équipe de simulation est manquante.");
        List<Representative> normalized=new ArrayList<>();for(Representative rep:proposed){if(rep==null||rep.id()==null||!rep.id().matches("[0-9a-fA-F-]{36}"))throw new IllegalArgumentException("Identifiant de commercial invalide.");normalized.add(make(rep.id(),new RepresentativeInput(rep.name(),rep.department(),rep.region()),null));}
        validate(normalized);return List.copyOf(normalized);
    }
    private void validate(List<Representative> team){if(team.size()>150)throw new IllegalArgumentException("L'équipe est limitée à 150 commerciaux.");Set<String> names=new HashSet<>(),ids=new HashSet<>();for(var rep:team)if(!ids.add(rep.id())||!names.add(ExcelImporter.key(rep.name())))throw new IllegalArgumentException("Chaque commercial doit avoir un identifiant et un nom distincts.");}
}
