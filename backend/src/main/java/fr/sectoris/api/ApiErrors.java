package fr.sectoris.api;

import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import java.util.*;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(java.sql.SQLException.class)
    public ResponseEntity<Map<String,String>> storage(java.sql.SQLException error) {
        org.slf4j.LoggerFactory.getLogger(getClass()).warn("Échec de stockage SQL, état {}", error.getSQLState());
        return ResponseEntity.status(503).body(Map.of("message","La base de données est indisponible. Réessayez dans un instant."));
    }
    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class) public ResponseEntity<Map<String,String>> resource(){return ResponseEntity.status(404).body(Map.of("message","Ressource introuvable."));}
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class) public ResponseEntity<Map<String,String>> malformed(){return ResponseEntity.badRequest().body(Map.of("message","Le corps de la requête est invalide."));}
    @ExceptionHandler(IllegalArgumentException.class) public ResponseEntity<Map<String,String>> invalid(IllegalArgumentException e){return ResponseEntity.badRequest().body(Map.of("message",e.getMessage()));}
    @ExceptionHandler(IllegalStateException.class) public ResponseEntity<Map<String,String>> state(IllegalStateException e){return ResponseEntity.status(409).body(Map.of("message",e.getMessage()));}
    @ExceptionHandler(NoSuchElementException.class) public ResponseEntity<Map<String,String>> missing(NoSuchElementException e){return ResponseEntity.status(404).body(Map.of("message",e.getMessage()));}
    @ExceptionHandler(MaxUploadSizeExceededException.class) public ResponseEntity<Map<String,String>> large(){return ResponseEntity.status(413).body(Map.of("message","Le fichier dépasse la limite de 40 Mo."));}
    @ExceptionHandler(Exception.class) public ResponseEntity<Map<String,String>> other(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).error("API error",e);return ResponseEntity.status(500).body(Map.of("message","L'opération a échoué. Vérifiez le fichier ou consultez les journaux du backend."));}
}
