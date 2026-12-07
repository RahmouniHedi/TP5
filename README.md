# TP5 — Spring Cloud Config

Ce README regroupe les réponses aux questions du TP5 et les captures disponibles dans le dossier `screenshots/`. Le projet Spring se trouve dans `calculatrice-spring-cloud/`; le dépôt Git de configuration est son voisin `calculatrice-config-repo/`.

## Architecture et configuration

Les services utilisent Eureka pour la découverte (`8761`), Config Server pour les propriétés (`9999`), deux instances de `calcul-service` (`8081`, `8083`), `historique-service` (`8082`) et la passerelle (`8888`). Config Server lit le dépôt Git local configuré dans `config-service/src/main/resources/application.properties`.

Les propriétés métier sont externalisées dans `calculatrice-config-repo`. Le serveur fusionne `application.properties`, `{service}.properties`, puis `{service}-{profil}.properties`; les propriétés les plus spécifiques l'emportent. `spring.application.name`, `server.port` et `spring.config.import` restent localement dans chaque service : ils sont nécessaires pour identifier le service, distinguer ses instances et joindre le serveur de configuration.

## Réponses aux questions

### A.4 — Conception

1. L'adresse de Config Server doit être connue avant que le client puisse lui demander sa configuration. Eureka ne peut pas fournir cette adresse au bootstrap : le client devrait d'abord connaître l'adresse d'Eureka et avoir démarré son client de découverte.
2. Une panne de Config Server n'interrompt pas les calculs des instances déjà démarrées : elles gardent les valeurs chargées. Au redémarrage, `optional:` autorise l'absence de la source distante, mais des propriétés obligatoires comme `calcul.max-operande` peuvent encore empêcher la création du bean. Sans `optional:`, l'échec arrive directement au chargement de la configuration et indique plus clairement l'indisponibilité du serveur.
3. Après un changement dans Git et un refresh de 8081 seulement, 8081 utilise les nouvelles valeurs tandis que 8083 conserve les anciennes. Derrière la passerelle, les résultats dépendent alors de l'instance choisie : une même requête peut être acceptée par l'une et refusée par l'autre. Il faut rafraîchir chaque instance, ou diffuser le changement avec Spring Cloud Bus.

### B.1 — Identifiants Eureka

La propriété commune `eureka.instance.instance-id=${spring.application.name}:${server.port}` est résolue dans l'environnement local de chaque client. Les instances s'enregistrent donc sous `calcul-service:8081` et `calcul-service:8083`; le nom et le port ne sont pas fournis par le dépôt distant.

### C — Sources et priorité des propriétés

1. Pour `/calcul-service/dev`, le client retient `calcul.max-operande=100` de `calcul-service-dev.properties`, plutôt que `1000` de `calcul-service.properties`. C'est la règle de priorité des sources : la configuration propre au profil est prioritaire.
2. Répondre aux noms inconnus avec les propriétés communes est utile pour partager les valeurs globales et évite un 404. Mais une faute dans `spring.application.name` peut alors être masquée : le service peut démarrer sans sa configuration spécifique. Les valeurs obligatoires et le nom du service doivent donc être validés.

### D — Clients Config

1. Config Server ne fournit pas `server.port` ni `spring.application.name` depuis le dépôt : ces valeurs restent locales. Elles sont néanmoins présentes dans l'environnement effectif du client.
2. `optional:configserver:...` permet au démarrage de continuer si Config Server est indisponible, mais ne garantit pas que le service fonctionne sans propriétés métier requises. Sans `optional:`, le démarrage échoue immédiatement et explicitement. En production, une configuration distante indispensable devrait généralement être obligatoire afin d'échouer rapidement plutôt que de fonctionner avec une configuration incomplète.
3. Pour éviter d'exposer les propriétés via la passerelle, ne pas créer de route vers Config Server (ou protéger cette route et le serveur par authentification/autorisation). Pour les secrets stockés dans Git, utiliser le chiffrement Spring Cloud Config (`{cipher}`) avec une clé détenue par Config Server. Le chiffrement ne remplace pas le contrôle d'accès.

### E — Refresh et modifications de configuration

1. Le refresh est adressé au microservice client : celui-ci redemande sa configuration à Config Server. Config Server lit le dépôt au moment de la requête et n'a pas d'environnement client à recharger.
2. Comportement après `POST /actuator/refresh` :

   | Déclaration | Comportement |
   |---|---|
   | `@Value` dans un bean `@RefreshScope` | Le bean est recréé à sa prochaine utilisation et reçoit la nouvelle valeur. |
   | `@Value` dans un bean ordinaire | La valeur initiale reste dans le bean; un redémarrage est nécessaire. |
   | Attribut d'un bean `@ConfigurationProperties` | Les propriétés sont re-liées sur le bean après la modification de l'environnement. |

   Pour une configuration qui doit évoluer à chaud, regrouper les paramètres liés dans un bean mutable `@ConfigurationProperties`; pour les beans qui lisent directement avec `@Value`, utiliser `@RefreshScope` et vérifier que les beans dépendants peuvent aussi être actualisés.
3. Le serveur configuré avec un dépôt `file:///` lit le répertoire local à chaque requête : une modification non commitée est donc visible dans la réponse de configuration, mais `version` reste l'identifiant du dernier commit. Après le commit, le contenu est identique et `version` devient le nouvel identifiant. Avec un dépôt Git distant cloné par le serveur, une modification locale non poussée n'est pas visible : elle doit d'abord être poussée, puis récupérée par le serveur.

### F — Profils

1. `calculatrice.equipe` et les propriétés `eureka.instance.*` proviennent du fichier commun `application.properties`. Les variables `${spring.application.name}` et `${server.port}` sont résolues dans l'environnement local de chaque instance. Il n'est donc pas nécessaire de recopier ces paramètres dans `calcul-service-prod.properties`.
2. Créer `application-prod.properties` dans le dépôt et y ajouter :

   ```properties
   eureka.instance.lease-renewal-interval-in-seconds=30
   ```

   Cette valeur de profil surcharge la valeur commune uniquement en production.

## Questions de synthèse

1. Comparaison TP4/TP5 et observation correspondante :

   | Aspect | Différence | Étape(s) |
   |---|---|---|
   | Nombre de programmes | Ajout de Config Server et du dépôt Git; six programmes au total. | B, C.5, D.6 |
   | Dépendances | Config Server; Config Client et Actuator dans les services métier. | C.1, D.1, D.5 |
   | Emplacement des propriétés | Propriétés métier et communes externalisées; bootstrap toujours local. | B.1, D.1, D.5 |
   | Propriétés communes | Eureka, LoadBalancer et en-têtes communs configurés une fois. | B.1, D.4, D.6 |
   | Modification d'une valeur | Commit puis refresh, sans reconstruire l'application. | E.1–E.3 |
   | Environnements | Propriétés spécifiques aux profils dev et prod. | C.5, F.1–F.3 |
   | Historique | Git conserve les changements et le serveur expose le commit dans `version`. | B.2, C.5, E.1, E.3 |
   | Lecture dans le code | `@Value` avec `@RefreshScope` ou `@ConfigurationProperties`. | D.4, D.5, E.3 |
   | Actuator | Refresh et inspection de l'environnement exposés par les services métier. | D.4–D.6, E.1–E.3 |
   | Ordre de lancement | Eureka, Config Server, services clients, puis passerelle. | C, D.6 |

2. Démarrage d'`historique-service` avec `--spring.profiles.active=dev` :

   ```text
   historique-service lit son application.properties local
     -> demande GET /historique-service/dev à config-service:9999
     -> config-service lit historique-service-dev.properties
        puis historique-service.properties et application.properties
     -> renvoie l'environnement fusionné et l'identifiant Git
     -> historique-service conserve localement son nom, son port 8082
        et son adresse Config Server; les paramètres distants s'ajoutent
     -> HistoriqueParams reçoit maxOperations=3 (le profil dev prévaut sur 2)
     -> historique-service s'enregistre auprès d'Eureka:8761
   ```

   Le client ne lit pas le dépôt directement : seul Config Server y accède.
3. Les trois propriétés conservées localement sont `spring.application.name` (pour demander le bon environnement), `server.port` (pour distinguer les instances) et `spring.config.import` (pour connaître l'adresse du serveur avant de le contacter).
4. `optional:` permet de démarrer même si le serveur est indisponible, mais peut laisser des paramètres requis absents et entraîner un échec ultérieur ou un démarrage partiel. En production, si la configuration distante est indispensable, je rendrais l'import obligatoire et ferais échouer l'application rapidement.
5. Spring Cloud Bus ajoute un broker de messages comme RabbitMQ ou Kafka. `POST /actuator/busrefresh` diffuse le changement aux clients au lieu d'envoyer un `POST /actuator/refresh` à chaque instance.
6. `@Value` est concis pour une valeur isolée, avec conversion de type, mais disperse la configuration et nécessite `@RefreshScope` pour être actualisé. `@ConfigurationProperties` regroupe des valeurs typées par préfixe, permet validation et documentation, et est re-lié au refresh si le bean est mutable. Je le préfère pour un ensemble cohérent de paramètres, et réserve `@Value` aux cas simples.
7. La clé de chiffrement est détenue par l'opérateur de Config Server, hors du dépôt (secret d'environnement ou keystore). L'opérateur chiffre une valeur avec `/encrypt`, puis stocke le texte chiffré préfixé par `{cipher}`; `/decrypt` permet de vérifier/déchiffrer une valeur avec le serveur. Config Server déchiffre les valeurs `{cipher}` lors de la préparation de la configuration transmise au client. Le serveur et le transport doivent donc aussi être protégés.
8. Pour que `gateway-service` devienne client Config, ajouter `spring-cloud-starter-config` dans son `pom.xml`, garder localement son nom, port, adresse Eureka et `spring.config.import`, puis créer `gateway-service.properties` (et éventuellement les fichiers de profil) dans le dépôt. On pourrait externaliser les routes pour les modifier sans reconstruire la passerelle. `eureka-service` peut également devenir client avec la dépendance, la configuration d'import et `eureka-service.properties`; il faudrait alors démarrer Config Server avant Eureka et éviter une dépendance circulaire.
9. `git revert <commit>` crée un nouveau commit qui annule la modification sans réécrire l'historique. Config Server sert alors la configuration restaurée et un nouvel identifiant de commit. Il faut rafraîchir chaque instance concernée une fois; Bus permet de diffuser le refresh.
10. Le mode `native` perd l'historique, les auteurs, les commits/labels et le retour arrière simple de Git; le partage et le versionnement du dossier doivent être gérés autrement. Il suffit pour une configuration simple, locale ou peu changeante, quand audit et rollback ne sont pas nécessaires.
11. Depuis `calculatrice-spring-cloud/`, construire les cinq modules Maven :

   ```powershell
   mvn clean package -DskipTests
   ```

   Lancer ensuite chaque commande dans un terminal distinct, dans l'ordre :

   ```powershell
   java -jar eureka-service\target\eureka-service-0.0.1-SNAPSHOT.jar
   java -jar config-service\target\config-service-0.0.1-SNAPSHOT.jar
   java -jar calcul-service\target\calcul-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev
   java -jar calcul-service\target\calcul-service-0.0.1-SNAPSHOT.jar --server.port=8083 --spring.profiles.active=prod
   java -jar historique-service\target\historique-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev
   java -jar gateway-service\target\gateway-service-0.0.1-SNAPSHOT.jar
   ```

   Le dépôt `calculatrice-config-repo` doit être présent au chemin défini dans `config-service/src/main/resources/application.properties`. Les ports sont `8761`, `9999`, `8081`, `8083`, `8082` et `8888`.

## Historique Git du dépôt de configuration

Sortie de `git log --oneline` :

```text
8ff5364 Abaissement historique et mise a jour equipe
530f6ce Augmentation limite calculatrice a 2000
9554b5f Configuration initiale de la calculatrice
```

## Tests et résultats

Les réponses attendues ci-dessous résument les étapes demandées; seules les captures répertoriées dans la section suivante sont fournies dans le dossier de captures.

| Étape | Requête | Statut | Résultat attendu |
|---|---|---:|---|
| C.5 | `GET http://localhost:9999/calcul-service/default` | 200 | `calcul.max-operande=1000`, profil default. |
| C.5 | `GET http://localhost:9999/calcul-service/dev` | 200 | Limite 100; la source dev l'emporte. |
| C.5 | `GET http://localhost:9999/calcul-service/prod` | 200 | Limite 1000000. |
| C.5 | `GET http://localhost:9999/historique-service/dev` | 200 | `historique.max-operations=3`. |
| C.5 | `GET http://localhost:9999/application/default` et `/inconnu-service/default` | 200 | Propriétés communes seulement. |
| D.4 | `GET http://localhost:8081/calcul/config` | 200 | Configuration default : port 8081, limite 1000, message et équipe. |
| D.4 | `GET http://localhost:8081/calcul/somme?a=5000&b=1` | 400 | `Erreur : operande hors limite (max 1000)`. |
| D.5 | `GET http://localhost:8082/operations/config` | 200 | Configuration default : limite 50. |
| D.5 | `POST http://localhost:8082/operations` avec `{"operateur":"somme","a":8,"b":2}` | 201 | Opération 1 créée, résultat `10.0`. |
| D.5 | `POST /operations` avec un opérande `5000` | 400 | Erreur de limite calcul-service transmise par Feign. |
| D.6 | Répéter `GET http://localhost:8888/calcul-service/calcul/config` | 200 | Les ports 8081 et 8083 alternent; même profil = mêmes propriétés. |
| E.1 | `GET http://localhost:9999/calcul-service/default` après commit | 200 | Limite 2000; version égale au commit servi. |
| E.1 | Refresh de 8081, puis `GET /calcul/config` | 200 | Nouvelle limite; `1500+1` retourne 1501. Rafraîchir séparément chaque instance. |
| E.3 | Refresh de 8082, puis `GET /operations/config` | 200 | Limite 2 et nouveau message; un `@Value` ordinaire garde l'ancienne valeur. |
| F.1 | `GET /calcul/config` sur 8081 en dev | 200 | Limite 100; `99+1` retourne 100, `150+1` retourne 400. |
| F.2 | `GET /calcul/config` sur 8083 en prod | 200 | Limite 1000000. La passerelle doit montrer l'alternance dev/prod si les profils divergent. |
| F.3 | `GET /operations/config` sur 8082 en dev | 200 | Limite 3; trois créations 201, la quatrième 409. |

## Captures d'écran fournies

### Tableau de bord Eureka

`CALCUL-SERVICE` est enregistré avec deux instances (8081 et 8083); Config,
Gateway et Historique sont également présents.

![Tableau Eureka : quatre services, dont deux instances de calcul-service](screenshots/eurika%20verfication%20.png)

### POST `/actuator/refresh`

La requête sur 8081 répond 200 avec `[]`, ce qui indique qu'aucune propriété
n'a changé lors de cette requête.

![Réponse de POST actuator refresh](screenshots/actuaotor.png)

### Configuration de calcul-service

La réponse montre le port 8081, le profil `default`, la limite 2000 et les
valeurs des modifications E.1/E.3.

![Réponse de configuration calcul-service](screenshots/config%20controller.png)

### Appels via la passerelle

Les deux appels réussissent, mais montrent tous les deux la configuration
`default` de l'instance 8081 : cette capture ne prouve pas l'alternance dev/prod.

![Deux réponses de calcul config via la passerelle](screenshots/GET%208888calcul-servicecalculconfig%20Responses.png)

### Six configurations de lancement

La fenêtre Services d'IntelliJ montre les six configurations de lancement.

![Six configurations de lancement du TP](screenshots/6%20instances.png)