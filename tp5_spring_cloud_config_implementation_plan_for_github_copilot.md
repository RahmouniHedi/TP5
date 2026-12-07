# TP5 Implementation Plan — Spring Cloud Config (Calculatrice Microservices)

> **Target Audience:** GitHub Copilot (IntelliJ IDEA Agent / Edit / Chat) & Developer  
> **Source Project:** TP4 (`calculatrice-spring-cloud` — Spring Boot `4.0.9`, Spring Cloud `2025.1.x`, JDK `21+`, Maven `3.9+`)  
> **Goal:** Upgrade the TP4 microservices calculator architecture by adding centralized Git-backed configuration (`config-service`), converting `calcul-service` and `historique-service` into Config Clients with Actuator hot-refresh, and configuring `dev` / `prod` profiles.

---

## 0. Current Project Analysis & Pre-Flight Checks

### Existing TP4 Modules (from workspace inspection)
| Module | Port | Package | TP5 Status |
| :--- | :--- | :--- | :--- |
| Root `pom.xml` | — | — | **Modify:** Add `<module>config-service</module>` |
| `eureka-service` | `8761` | `com.exemple.eureka` | **Keep unchanged** (note: uses Maven `pom.xml`; ignore leftover Gradle files) |
| `gateway-service` | `8888` | `com.exemple.gateway` | **Keep unchanged** (dynamic discovery routes already configured in `application.yml`) |
| `calcul-service` | `8081` / `8083` | `com.exemple.calcul` | **Modify:** Add Config Client, Actuator, `ConfigController`, `@RefreshScope`, and operand limit checks |
| `historique-service` | `8082` | `com.exemple.historique` | **Modify:** Add Config Client, Actuator, `HistoriqueParams`, `HistoriqueConfigController`, and history size limit |
| `config-service` | `9999` | `com.exemple.config` | **Create new module** (Spring Cloud Config Server) |

### ⚠️ Important Workspace Warning
- The root project contains a `.gitmodules` file and `calcul-service/` appeared empty in the archive export (likely configured as a Git submodule).
- **Action before coding:** Verify that `calcul-service/pom.xml` and `calcul-service/src/...` exist locally in IntelliJ. If empty, run `git submodule update --init --recursive` or restore the TP4 `calcul-service` files first.
- Verify Git identity is configured (`git config --global user.name` and `user.email`) because Part B requires committing to a new Git repository.

### Copilot Guardrails (Strict Rules)
1. **Do NOT modify** `eureka-service` or `gateway-service`.
2. **Do NOT add `<version>` tags** to `org.springframework.cloud` dependencies; versions are managed by the `spring-cloud-dependencies` BOM (`2025.1.x`).
3. **Do NOT add `@RefreshScope`** to `HistoriqueConfigController` — omitting it is intentional to demonstrate `@ConfigurationProperties` auto-rebinding vs. static `@Value` fields in Part E.3.
4. **Keep exact JSON field names, French messages, and HTTP status codes** as specified below so all TP test tables match.
5. **Do NOT place `calculatrice-config-repo` inside `calculatrice-spring-cloud`** — it must be a sibling directory.

---

## Phase 1 — Create External Git Configuration Repository (Part B)

Create a **sibling directory** next to the main project root (path must contain **no spaces and no accents**):

```text
<parent-dir>/
├── calculatrice-spring-cloud/     <-- Existing TP4/TP5 IntelliJ project
└── calculatrice-config-repo/      <-- NEW external Git repo
    ├── application.properties
    ├── calcul-service.properties
    ├── calcul-service-dev.properties
    ├── calcul-service-prod.properties
    ├── historique-service.properties
    ├── historique-service-dev.properties
    └── historique-service-prod.properties
```

### File Contents to Create in `../calculatrice-config-repo/`

1. **`application.properties`** (shared by all config clients)
```properties
# Proprietes communes a TOUS les microservices clients du serveur de configuration.
# Reglages Eureka du TP4, ecrits une seule fois
eureka.instance.instance-id=${spring.application.name}:${server.port}
eureka.instance.prefer-ip-address=true
eureka.instance.lease-renewal-interval-in-seconds=5
eureka.instance.lease-expiration-duration-in-seconds=10
eureka.client.registry-fetch-interval-seconds=5
spring.cloud.loadbalancer.cache.ttl=5s

# Swagger derriere la passerelle (en-tetes X-Forwarded-*)
server.forward-headers-strategy=framework

# Propriete commune de demonstration
calculatrice.equipe=Equipe Calculatrice - FSS
```

2. **`calcul-service.properties`**
```properties
calcul.max-operande=1000
calcul.message=Configuration par defaut (profil default)
```

3. **`calcul-service-dev.properties`**
```properties
calcul.max-operande=100
calcul.message=Profil dev : operandes limites a 100
```

4. **`calcul-service-prod.properties`**
```properties
calcul.max-operande=1000000
calcul.message=Profil prod : operandes limites a 1 000 000
```

5. **`historique-service.properties`**
```properties
historique.max-operations=50
historique.message=Configuration par defaut (profil default)
```

6. **`historique-service-dev.properties`**
```properties
historique.max-operations=3
historique.message=Profil dev : 3 operations au maximum
```

7. **`historique-service-prod.properties`**
```properties
historique.max-operations=1000
historique.message=Profil prod : 1000 operations au maximum
```

### Initialize Git Repository
Run in `../calculatrice-config-repo`:
```bash
git init
git add .
git commit -m "Configuration initiale de la calculatrice"
git log --oneline
```

---

## Phase 2 — Create `config-service` Module (Part C)

### Step 2.1 — Register Module in Root `pom.xml`
Add `<module>config-service</module>` inside `<modules>` in the root `pom.xml`:
```xml
<modules>
    <module>eureka-service</module>
    <module>config-service</module>
    <module>calcul-service</module>
    <module>historique-service</module>
    <module>gateway-service</module>
</modules>
```

### Step 2.2 — Create `config-service/pom.xml`
Mirror the parent/Spring Boot (`4.0.9`) and `spring-cloud-dependencies` BOM (`2025.1.x`) structure used in `eureka-service/pom.xml` or `historique-service/pom.xml`. Include these dependencies (no Swagger, no Lombok needed):
- `org.springframework.boot:spring-boot-starter-actuator`
- `org.springframework.cloud:spring-cloud-config-server`
- `org.springframework.cloud:spring-cloud-starter-netflix-eureka-client`
- Standard `spring-boot-starter-test` (test scope)

### Step 2.3 — Create `ConfigServiceApplication.java`
Path: `config-service/src/main/java/com/exemple/config/ConfigServiceApplication.java`
```java
package com.exemple.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.config.server.EnableConfigServer;

@SpringBootApplication
@EnableConfigServer
public class ConfigServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(ConfigServiceApplication.class, args);
    }
}
```

### Step 2.4 — Create `config-service/src/main/resources/application.properties`
*(Replace `<ABSOLUTE_PATH>` with the actual absolute path to `calculatrice-config-repo`, using forward slashes `/` even on Windows, e.g., `file:///C:/Users/.../calculatrice-config-repo`)*:
```properties
spring.application.name=config-service
server.port=9999

spring.cloud.config.server.git.uri=file:///<ABSOLUTE_PATH>/calculatrice-config-repo

eureka.client.service-url.defaultZone=http://localhost:8761/eureka
eureka.instance.instance-id=${spring.application.name}:${server.port}
eureka.instance.prefer-ip-address=true

management.endpoints.web.exposure.include=health
```

### Step 2.5 — Verify `config-service` (Part C.5)
Start `eureka-service` (8761), then `config-service` (9999). Confirm `CONFIG-SERVICE` is `UP (1)` in Eureka and verify:
- `GET http://localhost:9999/calcul-service/default`
- `GET http://localhost:9999/calcul-service/dev`
- `GET http://localhost:9999/calcul-service/prod`
- `GET http://localhost:9999/historique-service/dev`
- `GET http://localhost:9999/application/default`
- `GET http://localhost:9999/inconnu-service/default`
- `GET http://localhost:9999/calcul-service-dev.properties`
- `GET http://localhost:9999/calcul-service/default/main` (or `/master`)

---

## Phase 3 — Convert `calcul-service` to Config Client (Part D.1–D.4)

### Step 3.1 — Update `calcul-service/pom.xml`
Add two dependencies (no `<version>` tags):
```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-config</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
```

### Step 3.2 — Replace `calcul-service/src/main/resources/application.properties`
Remove the shared Eureka/LoadBalancer/Swagger properties (now served by Git) and keep only:
```properties
spring.application.name=calcul-service
server.port=8081

spring.config.import=optional:configserver:http://localhost:9999

eureka.client.service-url.defaultZone=http://localhost:8761/eureka

management.endpoints.web.exposure.include=health,env,refresh
management.endpoint.env.show-values=always
springdoc.show-actuator=true
```

### Step 3.3 — Create `ConfigController.java`
Path: `calcul-service/src/main/java/com/exemple/calcul/controller/ConfigController.java`
```java
package com.exemple.calcul.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/calcul/config")
@RefreshScope
public class ConfigController {

    @Value("${calcul.max-operande}")
    private int maxOperande;

    @Value("${calcul.message}")
    private String message;

    @Value("${calculatrice.equipe}")
    private String equipe;

    @Value("${server.port}")
    private int port;

    @Value("${spring.profiles.active:default}")
    private String profil;

    @GetMapping
    public Map<String, Object> config() {
        Map<String, Object> reponse = new LinkedHashMap<>();
        reponse.put("service", "calcul-service");
        reponse.put("port", port);
        reponse.put("profil", profil);
        reponse.put("maxOperande", maxOperande);
        reponse.put("message", message);
        reponse.put("equipe", equipe);
        return reponse;
    }
}
```

### Step 3.4 — Update `CalculController.java`
Path: `calcul-service/src/main/java/com/exemple/calcul/controller/CalculController.java`
1. Add `@RefreshScope` (`org.springframework.cloud.context.config.annotation.RefreshScope`) on the class.
2. Add field:
   ```java
   @Value("${calcul.max-operande}")
   private int maxOperande;
   ```
3. Add helper method:
   ```java
   private ResponseEntity<String> verifierLimite(int a, int b) {
       if (Math.abs(a) > maxOperande || Math.abs(b) > maxOperande) {
           return ResponseEntity.badRequest()
                   .body("Erreur : operande hors limite (max " + maxOperande + ")");
       }
       return null;
   }
   ```
4. At the beginning of `somme`, `soustraction`, `produit`, `division`, and the generic `GET /calcul/{operateur}` method (before the `System.out.println` trace), add:
   ```java
   ResponseEntity<String> erreur = verifierLimite(a, b);
   if (erreur != null) return erreur;
   ```

---

## Phase 4 — Convert `historique-service` to Config Client (Part D.5)

### Step 4.1 — Update `historique-service/pom.xml`
Add the same two dependencies:
```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-config</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
```

### Step 4.2 — Replace `historique-service/src/main/resources/application.properties`
```properties
spring.application.name=historique-service
server.port=8082

spring.config.import=optional:configserver:http://localhost:9999

eureka.client.service-url.defaultZone=http://localhost:8761/eureka

management.endpoints.web.exposure.include=health,env,refresh
management.endpoint.env.show-values=always
springdoc.show-actuator=true
```

### Step 4.3 — Create `HistoriqueParams.java`
Path: `historique-service/src/main/java/com/exemple/historique/config/HistoriqueParams.java`
```java
package com.exemple.historique.config;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "historique")
@Getter
@Setter
@ToString
public class HistoriqueParams {
    private int maxOperations;
    private String message;
}
```

### Step 4.4 — Update `HistoriqueServiceApplication.java`
Path: `historique-service/src/main/java/com/exemple/historique/HistoriqueServiceApplication.java`  
Add `@EnableConfigurationProperties(HistoriqueParams.class)` alongside `@SpringBootApplication` and `@EnableFeignClients`.

### Step 4.5 — Create `HistoriqueConfigController.java`
Path: `historique-service/src/main/java/com/exemple/historique/controller/HistoriqueConfigController.java`  
*(Reminder: **DO NOT** add `@RefreshScope` here.)*
```java
package com.exemple.historique.controller;

import com.exemple.historique.config.HistoriqueParams;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/operations/config")
public class HistoriqueConfigController {

    private final HistoriqueParams params;

    @Value("${server.port}")
    private int port;

    @Value("${spring.profiles.active:default}")
    private String profil;

    @Value("${calculatrice.equipe}")
    private String equipe;

    public HistoriqueConfigController(HistoriqueParams params) {
        this.params = params;
    }

    @GetMapping
    public Map<String, Object> config() {
        Map<String, Object> reponse = new LinkedHashMap<>();
        reponse.put("service", "historique-service");
        reponse.put("port", port);
        reponse.put("profil", profil);
        reponse.put("maxOperations", params.getMaxOperations());
        reponse.put("message", params.getMessage());
        reponse.put("equipe", equipe);
        return reponse;
    }
}
```

### Step 4.6 — Update `OperationController.java`
Path: `historique-service/src/main/java/com/exemple/historique/controller/OperationController.java`
1. Inject `private final HistoriqueParams params;` (update constructor if explicit, or rely on `@RequiredArgsConstructor` if already used).
2. At the beginning of the `POST /operations` (`creer`) method, before calling `calculer(op)`, add (using the exact list method name from `OperationService`):
```java
if (operationService.lister().size() >= params.getMaxOperations()) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(Map.of("erreur", "Historique plein : "
                    + params.getMaxOperations() + " operations au maximum"));
}
```

---

## Phase 5 — Create IntelliJ HTTP Request Helper (Optional for Part E)

Create `requetes.http` at the project root to easily trigger refresh endpoints if needed alongside Swagger UI:
```http
### Refresh calcul-service instance 1 (8081)
POST http://localhost:8081/actuator/refresh
Accept: application/json

### Refresh calcul-service instance 2 (8083)
POST http://localhost:8083/actuator/refresh
Accept: application/json

### Refresh historique-service (8082)
POST http://localhost:8082/actuator/refresh
Accept: application/json
```

---

## Phase 6 — Execution, Refresh & Profile Test Workflow (Parts D.6, E, F)

### Required Startup Order (6 Instances)
1. `eureka-service` (`8761`)
2. `config-service` (`9999`)
3. `calcul-service` instance 1 (`8081`) — default first, then `--spring.profiles.active=dev` in Part F.1
4. `calcul-service` instance 2 (`8083`) — `--server.port=8083`, then add `--spring.profiles.active=prod` in Part F.2
5. `historique-service` (`8082`) — default first, then `--spring.profiles.active=dev` in Part F.3
6. `gateway-service` (`8888`)

### Git Commits Required in `calculatrice-config-repo`
1. **Commit 1 (Part B.2):** Initial 7 files (`"Configuration initiale de la calculatrice"`).
2. **Commit 2 (Part E.1):** Update `calcul-service.properties` to `calcul.max-operande=2000` and `calcul.message=Limite relevee a 2000 (modification E.1)`. Test `POST /actuator/refresh` on 8081 and 8083.
3. **Commit 3 (Part E.3):** Update `historique-service.properties` (`historique.max-operations=2`, `historique.message=Limite abaissee a 2 (modification E.3)`) and `application.properties` (`calculatrice.equipe=Equipe Calculatrice - FSS (modification E.3)`). Test `POST /actuator/refresh` on 8082, 8081, and 8083.

---

## Phase 7 — Final Deliverables & Documentation Checklist

- [ ] **Maven multi-module project** compiles cleanly (`mvn clean package -DskipTests` from root builds all 5 modules).
- [ ] **Config repo archive:** Zip `calculatrice-config-repo/` (including its `.git/` folder) as `calculatrice-config-repo.zip` at the root of `calculatrice-spring-cloud`.
- [ ] **`README.md` updated** with:
  - Output of `git log --oneline` from `calculatrice-config-repo` (minimum 3 commits: B.2, E.1, E.3).
  - Written answers to all questions: **A.4 (1–3)**, **B.1**, **C.1–C.2**, **D.1–D.3**, **E.1–E.3**, **F.1–F.2**, and **Questions de synthèse (1–11)**.
  - Test tables & screenshots for steps **C.5, D.4, D.5, D.6, E.1, E.3, F.1, F.2, F.3**.
- [ ] **Required Screenshots** (save in `screenshots/`):
  1. Eureka dashboard showing 4 services (`CALCUL-SERVICE (2)`, `CONFIG-SERVICE`, `GATEWAY-SERVICE`, `HISTORIQUE-SERVICE`).
  2. `POST /actuator/refresh` response (E.2) + `GET /calcul/config` before and after refresh.
  3. Two consecutive `GET http://localhost:8888/calcul-service/calcul/config` responses alternating `dev` (8081) and `prod` (8083) (F.2).
  4. All 6 consoles / IntelliJ Services view showing `started on port` (`8761`, `9999`, `8081`, `8083`, `8082`, `8888`) and `Located environment` with active profiles for `8081`, `8083`, and `8082`.