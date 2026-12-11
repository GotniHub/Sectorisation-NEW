package fr.sectoris.infrastructure;

import fr.sectoris.domain.Models.*;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.xssf.eventusermodel.*;
import org.apache.poi.xssf.model.SharedStrings;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;

@Component
public class ExcelImporter {
    public static final String SHEET="0.2_Exploitation AG";
    private final Geography geography;
    public ExcelImporter(Geography geography) { this.geography=geography; }
    public static String key(String s) { return Normalizer.normalize(s==null?"":s,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]",""); }
    public static String layer(String s) {
        Matcher m=Pattern.compile("CC(100|90|80|50)").matcher(key(s).toUpperCase(Locale.ROOT));
        return m.find()?"CC"+m.group(1):key(s).contains("sansca")?"Sans CA 2025":"Non renseigné";
    }
    public static String department(String raw,String postal) {
        String d=raw==null?"":raw.trim().toUpperCase(Locale.ROOT).replaceAll("\\.0$","");
        String cp=postal==null?"":postal.replaceAll("[^0-9]","");
        if(d.equals("20") || d.isBlank()) {
            if(cp.length()<5&&!cp.isEmpty()) cp="0".repeat(5-cp.length())+cp;
            if(cp.startsWith("20")) {try{return Integer.parseInt(cp)<20200?"2A":"2B";}catch(Exception ignored){return null;}}
            if(d.isBlank()&&cp.length()>=5) d=cp.startsWith("97")||cp.startsWith("98")?cp.substring(0,3):cp.substring(0,2);
        }
        if(d.matches("[0-9]")) d="0"+d;
        return d.matches("[0-9]{2,3}|2[AB]")?d:null;
    }
    public Dataset read(InputStream input,String filename) throws Exception {
        var digest=java.security.MessageDigest.getInstance("SHA-256");
        try(OPCPackage pkg=OPCPackage.open(new java.security.DigestInputStream(input,digest))) {
            return readPackage(pkg, filename, HexFormat.of().formatHex(digest.digest()));
        }
    }

    public Dataset read(Path file, String filename) throws Exception {
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        try (var input = new java.security.DigestInputStream(Files.newInputStream(file), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        // Loading the ZIP from a file keeps unused workbook sheets out of the heap.
        try (var pkg = OPCPackage.open(file.toFile(), PackageAccess.READ)) {
            return readPackage(pkg, filename, HexFormat.of().formatHex(digest.digest()));
        }
    }

    private Dataset readPackage(OPCPackage pkg, String filename, String fingerprint) throws Exception {
            XSSFReader reader=new XSSFReader(pkg); SharedStrings strings=new ReadOnlySharedStringsTable(pkg);
            var sheets=(XSSFReader.SheetIterator)reader.getSheetsData();
            while(sheets.hasNext()) {
                try(InputStream sheet=sheets.next()) {
                    if(!sheets.getSheetName().equals(SHEET)) continue;
                    Handler handler=new Handler(); var parser=XMLHelper.newXMLReader();
                    DataFormatter rawNumbers=new DataFormatter(Locale.US) {
                        @Override public String formatRawCellContents(double value,int index,String format) {return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();}
                        @Override public String formatRawCellContents(double value,int index,String format,boolean date1904) {return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();}
                    };
                    parser.setContentHandler(new XSSFSheetXMLHandler(reader.getStylesTable(),null,strings,handler,rawNumbers,false));
                    parser.parse(new org.xml.sax.InputSource(sheet));
                    return handler.finish(filename,fingerprint);
                }
            }
            throw new IllegalArgumentException("La feuille « "+SHEET+" » est absente du classeur.");
    }
    private class Handler implements XSSFSheetXMLHandler.SheetContentsHandler {
        final Map<Integer,String> cells=new TreeMap<>(); final List<Client> clients=new ArrayList<>();
        final List<String> headers=new ArrayList<>(); final Map<String,Integer> columns=new HashMap<>();
        final Set<String> ids=new HashSet<>(); final Map<String,Integer> rejects=new TreeMap<>();
        int header=-1,row,source=0,duplicate=0;
        public void startRow(int n) {row=n;cells.clear();}
        public void cell(String reference,String value,XSSFComment comment) { cells.put(new CellReference(reference).getCol()+0,value==null?"":value.trim()); }
        String get(String... names) {for(String name:names){Integer i=columns.get(key(name));if(i!=null)return cells.getOrDefault(i,"");}return "";}
        void reject(String why) {rejects.merge(why,1,Integer::sum);}
        public void endRow(int n) {
            if(header<0) {
                if(n>11) throw new IllegalArgumentException("En-tête introuvable dans les 12 premières lignes.");
                Set<String> keys=new HashSet<>();for(String s:cells.values())keys.add(key(s));
                if(!keys.contains("codeduclient")||!keys.contains("canf2025")||!keys.contains("nbredevisiteannuel"))return;
                header=n; int last=cells.keySet().stream().mapToInt(i->i).max().orElse(0);
                for(int i=0;i<=last;i++){String h=cells.getOrDefault(i,"");headers.add(h);columns.putIfAbsent(key(h),i);}
                for(String required:List.of("Commercial","CC CA","CC Par Région & Circuit","Ne pas prendre"))
                    if(!columns.containsKey(key(required))) throw new IllegalArgumentException("Colonne obligatoire absente : "+required);
                if(!columns.containsKey("ndep")&&!columns.containsKey("codepostal"))throw new IllegalArgumentException("Département ou code postal requis.");
                return;
            }
            String id=get("Code du client"); if(id.isBlank())return; source++;
            String dep=department(get("N°Dep","Département"),get("Code postal"));
            if(dep==null||!geography.contains(dep)){reject("Département absent du fond cartographique");return;}
            double ca,visits;
            try {ca=number(get("CANF 2025"));visits=number(get("Nbre de Visite Annuel"));}
            catch(Exception e){reject("CANF ou visites non numériques (ou formule sans cache)");return;}
            if(visits<0){reject("Visites négatives");return;}
            if(!ids.add(id)){duplicate++;reject("Code client dupliqué");return;}
            Map<String,String> divisions=new LinkedHashMap<>();
            for(String h:headers)if(key(h).startsWith("bassin"))divisions.put(h,label(get(h)));
            clients.add(new Client(id,n+1,label(get("Nom du client")),get("Code postal"),dep,label(get("Région admnistrative","Région administrative")),
                Map.copyOf(divisions),layer(get("CC CA 2","CC CA")),layer(get("CC Par Région & Circuit")),get("CC CA 2","CC CA"),
                label(get("Circuit_de_distribution")),get("Commercial"),label(get("Ne pas prendre")),ca,visits));
        }
        Dataset finish(String filename,String fingerprint) {
            if(header<0||clients.isEmpty())throw new IllegalArgumentException("Aucune ligne client exploitable.");
            List<String> warnings=new ArrayList<>(); rejects.forEach((why,count)->warnings.add(count+" lignes exclues : "+why));
            warnings.add("Les positions des commerciaux sont simulées dans leur département dominant ; les domiciles réels sont inconnus.");
            warnings.add("Les clients sont localisés au niveau du département ; aucun trajet routier n'est calculé.");
            return new Dataset(fingerprint,filename,SHEET,header+1,List.copyOf(clients),List.copyOf(headers),warnings,source,source-clients.size(),Instant.now().toString());
        }
    }
    static String label(String s){return s==null||s.isBlank()?"Non renseigné":s;}
    static double number(String raw) {
        if(raw==null||raw.isBlank())throw new IllegalArgumentException("Valeur vide");
        double value=Double.parseDouble(raw.replace("\u00a0","").replace(" ","").replace(",",""));
        if(!Double.isFinite(value))throw new IllegalArgumentException("Valeur non finie");return value;
    }
}
