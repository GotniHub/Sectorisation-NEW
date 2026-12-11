# Déployer Sectoris sur un espace gratuit

Le service web Java sert aussi l’interface React. Le projet Supabase conserve le classeur, les équipes et les scénarios dans le schéma PostgreSQL privé `sectoris`. Le mot de passe de l’espace Sectoris donne accès à l’ensemble de ce portefeuille.

## Préparer le projet Supabase

1. Dans une organisation **Free**, créer un projet dédié et vide. Choisir une région européenne, de préférence proche de Francfort. Vérifier dans la facturation que le plan reste gratuit et que le quota de projets actifs le permet. [Offres Supabase](https://supabase.com/pricing)
2. Dans **Connect → Session pooler**, relever l’hôte et la référence du projet. Le pooler en mode session accepte l’IPv4 sur le port **5432**. Dans les réglages de la base, activer l’obligation de TLS sur ce nouveau projet. [Connexion](https://supabase.com/docs/guides/database/connecting-to-postgres) · [TLS](https://supabase.com/docs/guides/platform/ssl-enforcement)
3. Depuis le dossier du projet, avec le client PostgreSQL `psql` installé, exécuter les commandes PowerShell suivantes. Remplacer les deux valeurs entre chevrons par celles du panneau **Connect**. Saisir le mot de passe administrateur lorsque `psql` le demande, puis un nouveau mot de passe pour `sectoris_app`. Le script réserve à ce rôle les droits de création dans le seul schéma `sectoris`. Laisser ce schéma privé dans les réglages de la Data API.

```powershell
$env:PGSSLMODE = 'verify-full'
$env:PGSSLROOTCERT = (Resolve-Path './deploy/supabase-prod-ca-2021.crt').Path
psql -h '<hôte-du-session-pooler>' -p 5432 -U 'postgres.<référence>' -d postgres -W -f './deploy/prepare-role.sql'
```

Le certificat racine fourni est le certificat public Supabase Root 2021 CA. Sa validité se termine le 26 avril 2031. Supabase publie le téléchargement dans sa [documentation de connexion](https://supabase.com/docs/guides/integrations/build-a-supabase-oauth-integration/database-token-access-for-trusted-partners#step-4-connect). L’image ajoute ce certificat au magasin de confiance de Java, qui conserve aussi les autorités publiques. La connexion vérifie le certificat et le nom d’hôte pour les points de connexion directs ou via le pooler. Pour un client psql utilisant un pooler dont la chaîne dépend d’une autorité publique, indiquer dans PGSSLROOTCERT un fichier PEM réunissant les racines publiques de confiance et la racine Supabase.

## Publier le service

1. Dans le dossier source du poste, exécuter `powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\scripts\package-cloud.ps1`. Extraire `output/deployment/sectoris-cloud.zip` dans un dossier neuf. Placer uniquement son contenu à la racine d’un nouveau dépôt Git **privé**. L’archive contient le code, le fond géographique et les fichiers de déploiement. Le classeur, les copies de scénarios, le dossier Git et les secrets en sont exclus.
2. Dans un espace Render **Hobby sans moyen de paiement**, choisir **New → Blueprint**, autoriser le dépôt privé et sélectionner le fichier `render.yaml`. Vérifier qu’un seul **Web Service / Free** est annoncé. Conserver l’hébergement en veille et la taille gratuite. Interrompre l’opération si un écran propose une carte ou une offre payante.
3. Renseigner les trois variables privées dans Render. Pour la connexion par pooler, le nom d’utilisateur contient un point et la référence du projet. Le mot de passe se saisit tel quel dans son propre champ.

| Variable | Valeur |
| --- | --- |
| `SECTORIS_DB_URL` | `jdbc:postgresql://<hôte-du-session-pooler>:5432/postgres` |
| `SECTORIS_DB_USER` | `sectoris_app.<référence>` |
| `SECTORIS_DB_PASSWORD` | Mot de passe du rôle `sectoris_app` |

4. Attendre le statut **Live**. Copier l’adresse HTTPS du service dans Render. Dans **Environment**, afficher la valeur générée de `SECTORIS_ACCESS_PASSWORD` et la conserver dans un gestionnaire de mots de passe. Ouvrir l’adresse avec le nom d’utilisateur **sectoris** et ce mot de passe.
5. Pour reprendre le classeur **et** les scénarios du poste, compiler d’abord le projet local. Exécuter depuis ce poste `scripts/migrate-supabase.ps1` pour prévisualiser les éléments. Définir localement les trois variables de connexion de l’étape 3, puis exécuter le script avec `-Apply` sur la base encore vide. Pour le client Java local, la variable facultative `SECTORIS_DB_ROOT_CERT` accepte le chemin d’un fichier PEM contenant les autorités nécessaires. Redémarrer le service Render après migration pour recharger le jeu de données. Si seule une nouvelle bibliothèque est souhaitée, importer le classeur dans l’application protégée. Vérifier les totaux avant de créer une simulation.

## Contrôles et limites

- Depuis une fenêtre privée, l’URL de l’application et les données de `/api/dataset` demandent une authentification. Seul `/api/health` répond sans identifiants. Après import, lancer une simulation, redémarrer le service depuis Render, puis contrôler le classeur et rouvrir le scénario.
- Les heures gratuites sont partagées dans l’espace Render. Le service se met en veille après 15 minutes sans trafic et peut demander environ une minute au premier accès. Sans moyen de paiement, les quotas épuisés peuvent suspendre le service ou les nouvelles compilations. Un espace déjà facturé peut entraîner des frais de bande passante ou de construction même avec un service Free. Supabase peut aussi mettre en pause un projet Free inactif. [Limites Render Free](https://render.com/docs/free) · [Facturation Supabase](https://supabase.com/docs/guides/platform/billing-on-supabase)
- Sur le poste Windows avec le classeur 2025, le moteur a chargé 12 564 magasins et produit les 59 portefeuilles du test de proximité à 24 départs avec un tas Java limité à 280 Mio. Pic du processus mesuré à 452 Mio. Cette mesure locale valide le réglage JVM sur ce jeu de données. Les temps de réponse et la mémoire du conteneur Render doivent être vérifiés après publication.
