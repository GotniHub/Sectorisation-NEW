package fr.sectoris.domain;

import java.time.Instant;
import java.util.*;

public final class Models {
    private Models() {}
    public record Client(String id, int sourceRow, String name, String postalCode, String department,
        String adminRegion, Map<String,String> divisions, String nationalLayer, String regionalLayer,
        String nationalLabel, String circuit, String commercial, String status, double ca, double visits) {}
    public record Department(String code, String name, double longitude, double latitude, Set<String> neighbors) {}
    public record Dataset(String id, String filename, String sheet, int headerRow, List<Client> clients,
        List<String> columns, List<String> warnings, int sourceRows, int rejectedRows, String importedAt) {}
    public record Representative(String id, String name, String department, String region, double longitude,
        double latitude, String address, boolean simulated, int currentClients, double currentCa, double currentVisits) {}
    public record Filter(String department, String division, String adminRegion, String nationalLayer,
        String regionalLayer, String commercial, boolean takeOnly, String divisionColumn, double etpCapacity) {
        public String column() { return divisionColumn == null || divisionColumn.isBlank() ? "Bassin_5_new_2" : divisionColumn; }
        public double capacity() { return etpCapacity > 0 ? etpCapacity : 949; }
    }
    public record Metrics(int clients, double ca, double visits, double etp) {}
    public record LayerSummary(String division, String layer, Metrics national, Metrics regional) {}
    public record DepartmentSummary(String code, String name, String division, List<String> divisions,
        String region, Metrics metrics, int commercials, Map<String,Integer> nationalLayers, Map<String,Integer> regionalLayers) {}
    public record Overview(String datasetId, Metrics totals, List<DepartmentSummary> departments,
        List<LayerSummary> layers, List<String> divisions, List<String> regions, List<String> nationalLayers,
        List<String> regionalLayers, List<String> commercials, List<String> divisionColumns, List<String> warnings, int mixedDepartments) {}
    public record OptimizationRequest(int sectors, double caWeight, double visitsWeight, double clientsWeight,
        double geographyWeight, double tolerance, int starts, long seed, boolean takeOnly, List<String> departments,
        List<String> nationalLayers, List<String> regionalLayers, boolean connectCorsica, Map<String,Integer> lockedDepartments,
        String divisionColumn, double etpCapacity, boolean assignRepresentatives, boolean hierarchical, boolean allowDepartmentSharing, ProximityOptions proximity) {
        public OptimizationRequest(int sectors,double caWeight,double visitsWeight,double clientsWeight,double geographyWeight,double tolerance,int starts,long seed,boolean takeOnly,List<String> departments,List<String> nationalLayers,List<String> regionalLayers,boolean connectCorsica,Map<String,Integer> lockedDepartments,String divisionColumn,double etpCapacity,boolean assignRepresentatives,boolean hierarchical,boolean allowDepartmentSharing) {
            this(sectors,caWeight,visitsWeight,clientsWeight,geographyWeight,tolerance,starts,seed,takeOnly,departments,nationalLayers,regionalLayers,connectCorsica,lockedDepartments,divisionColumn,etpCapacity,assignRepresentatives,hierarchical,allowDepartmentSharing,null);
        }
        public OptimizationRequest(int sectors,double caWeight,double visitsWeight,double clientsWeight,double geographyWeight,double tolerance,int starts,long seed,boolean takeOnly,List<String> departments,List<String> nationalLayers,List<String> regionalLayers,boolean connectCorsica,Map<String,Integer> lockedDepartments,String divisionColumn,double etpCapacity,boolean assignRepresentatives) {
            this(sectors,caWeight,visitsWeight,clientsWeight,geographyWeight,tolerance,starts,seed,takeOnly,departments,nationalLayers,regionalLayers,connectCorsica,lockedDepartments,divisionColumn,etpCapacity,assignRepresentatives,false,false);
        }
        public OptimizationRequest hierarchy(boolean sharing) {return new OptimizationRequest(sectors,caWeight,visitsWeight,clientsWeight,geographyWeight,tolerance,starts,seed,takeOnly,departments,nationalLayers,regionalLayers,connectCorsica,lockedDepartments,divisionColumn,etpCapacity,true,true,sharing);}
        public OptimizationRequest hierarchy(boolean sharing,ProximityOptions options) {return new OptimizationRequest(sectors,caWeight,visitsWeight,clientsWeight,geographyWeight,tolerance,starts,seed,takeOnly,departments,nationalLayers,regionalLayers,connectCorsica,lockedDepartments,divisionColumn,etpCapacity,true,true,sharing,sharing?options:null);}
    }
    public record Sector(String id, String name, List<String> departments, Metrics metrics, double caDeviation,
        double visitsDeviation, double clientsDeviation, boolean connected, double longitude, double latitude,
        String representativeId, String representativeName, double representativeDistanceKm) {}
    public record Quality(double caCv, double visitsCv, double clientsCv, double worstDeviation, boolean withinTolerance,
        double objective, int starts, long durationMs, List<String> warnings, double baselineCaCv, double baselineVisitsCv, double baselineClientsCv) {}
    public record SubSector(String id,String parentId,String name,List<String> departments,Metrics metrics,double caDeviation,
        double visitsDeviation,double clientsDeviation,boolean connected,double longitude,double latitude,
        String representativeId,String representativeName,double representativeDistanceKm,List<LayerSummary> layers,
        List<DepartmentSummary> departmentDetails,String unitMode,ProximityMetrics proximityMetrics) {
        public SubSector(String id,String parentId,String name,List<String> departments,Metrics metrics,double caDeviation,double visitsDeviation,double clientsDeviation,boolean connected,double longitude,double latitude,String representativeId,String representativeName,double representativeDistanceKm,List<LayerSummary> layers,List<DepartmentSummary> departmentDetails,String unitMode){this(id,parentId,name,departments,metrics,caDeviation,visitsDeviation,clientsDeviation,connected,longitude,latitude,representativeId,representativeName,representativeDistanceKm,layers,departmentDetails,unitMode,null);}
    }
    public record ParentBalance(String sectorId,int subsectors,double caCv,double visitsCv,double clientsCv,double worstDeviation,boolean withinTolerance) {}
    public record HierarchyQuality(int representativesUsed,int representativesTotal,int subsectors,double caCv,double visitsCv,
        double clientsCv,double worstDeviation,List<ParentBalance> parents,List<String> warnings) {}
    public record Scenario(String id, String datasetId, String name, Instant createdAt, OptimizationRequest parameters,
        List<Sector> sectors, Map<String,String> assignment, Quality quality,List<Representative> team,List<SubSector> subsectors,
        Map<String,String> clientAssignment,HierarchyQuality hierarchyQuality) {
        public Scenario {team=team==null?List.of():List.copyOf(team);subsectors=subsectors==null?List.of():List.copyOf(subsectors);clientAssignment=clientAssignment==null?Map.of():Map.copyOf(clientAssignment);}
        public Scenario(String id,String datasetId,String name,Instant createdAt,OptimizationRequest parameters,List<Sector> sectors,Map<String,String> assignment,Quality quality) {this(id,datasetId,name,createdAt,parameters,sectors,assignment,quality,List.of(),List.of(),Map.of(),null);}
        public Scenario renamed(String value){return new Scenario(id,datasetId,value,createdAt,parameters,sectors,assignment,quality,team,subsectors,clientAssignment,hierarchyQuality);}
        public Scenario withSectors(List<Sector> value){return new Scenario(id,datasetId,name,createdAt,parameters,value,assignment,quality,team,subsectors,clientAssignment,hierarchyQuality);}
    }
    public record RepresentativeInput(String name,String department,String region) {}
    public record ProximityOptions(double maxDistanceKm,double maxExtraDistanceKm,double distanceWeight) {
        public void validate(){if(!Double.isFinite(maxDistanceKm)||maxDistanceKm<1||maxDistanceKm>2000||!Double.isFinite(maxExtraDistanceKm)||maxExtraDistanceKm<0||maxExtraDistanceKm>2000||!Double.isFinite(distanceWeight)||distanceWeight<0||distanceWeight>20)throw new IllegalArgumentException("Proximité : rayon de 1 à 2000 km, marge de 0 à 2000 km et priorité de 0 à 20.");}
        public boolean allows(double distance,double nearest){return distance<=maxDistanceKm+1e-7&&distance<=nearest+maxExtraDistanceKm+1e-7;}
    }
    public record ProximityMetrics(double meanKm,double p95Km,double maxKm,double maxExtraKm,int violations,int postalClients,int departmentClients) {}
    public record ClientPosition(double longitude,double latitude,String precision) {}
    public record PortfolioShare(String subsectorId,Metrics metrics) {}
    public record PortfolioPoint(String department,String postalCode,double longitude,double latitude,String precision,List<PortfolioShare> shares) {}
    public record HierarchyRequest(List<Representative> team,boolean allowDepartmentSharing,Map<String,Integer> subsectorCounts,ProximityOptions proximity) {
        public HierarchyRequest(List<Representative> team,boolean allowDepartmentSharing,Map<String,Integer> subsectorCounts){this(team,allowDepartmentSharing,subsectorCounts,null);}
    }
    public record ScenarioEntry(String id, String name, Instant createdAt, int sectors, double worstDeviation, String datasetId) {}
    public record AssignmentRequest(Map<String,String> representatives) {}
    public record Page<T>(List<T> items, long total, int page, int size) {}
}
