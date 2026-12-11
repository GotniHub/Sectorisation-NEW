package fr.sectoris.application;

import fr.sectoris.domain.Models.*;
import fr.sectoris.infrastructure.Geography;
import java.util.*;

public final class RepresentativeAssignment {
    private RepresentativeAssignment() {}
    public static List<Sector> assign(List<Sector> sectors,List<Representative> reps,List<Client> clients) {
        if(reps.isEmpty())return sectors;
        int n=sectors.size(),m=Math.max(n,reps.size());double[][] cost=new double[n][m];
        for(int i=0;i<n;i++)for(int j=0;j<m;j++) {
            if(j>=reps.size()){cost[i][j]=1_000_000;continue;}
            Sector s=sectors.get(i);Representative r=reps.get(j);
            long retained=clients.stream().filter(c->s.departments().contains(c.department())&&c.commercial().equals(r.name())).count();
            cost[i][j]=Geography.km(r.longitude(),r.latitude(),s.longitude(),s.latitude())+50*(1-(double)retained/Math.max(1,s.metrics().clients()));
        }
        int[] assignment=hungarian(cost);List<Sector> result=new ArrayList<>();
        for(int i=0;i<n;i++){Sector s=sectors.get(i);int j=assignment[i];Representative r=j<reps.size()?reps.get(j):null;
            result.add(new Sector(s.id(),s.name(),s.departments(),s.metrics(),s.caDeviation(),s.visitsDeviation(),s.clientsDeviation(),s.connected(),s.longitude(),s.latitude(),r==null?null:r.id(),r==null?"Non affecté":r.name(),r==null?0:Geography.km(r.longitude(),r.latitude(),s.longitude(),s.latitude())));}
        return result;
    }
    public static int[] hungarian(double[][] cost) {
        int n=cost.length,m=cost[0].length;double[] u=new double[n+1],v=new double[m+1];int[] p=new int[m+1],way=new int[m+1];
        for(int i=1;i<=n;i++){p[0]=i;int j0=0;double[] min=new double[m+1];Arrays.fill(min,Double.POSITIVE_INFINITY);boolean[] used=new boolean[m+1];
            do{used[j0]=true;int i0=p[j0],j1=0;double delta=Double.POSITIVE_INFINITY;
                for(int j=1;j<=m;j++)if(!used[j]){double cur=cost[i0-1][j-1]-u[i0]-v[j];if(cur<min[j]){min[j]=cur;way[j]=j0;}if(min[j]<delta){delta=min[j];j1=j;}}
                for(int j=0;j<=m;j++)if(used[j]){u[p[j]]+=delta;v[j]-=delta;}else min[j]-=delta;j0=j1;
            }while(p[j0]!=0);
            do{int j1=way[j0];p[j0]=p[j1];j0=j1;}while(j0!=0);
        }
        int[] result=new int[n];for(int j=1;j<=m;j++)if(p[j]!=0)result[p[j]-1]=j-1;return result;
    }
}
