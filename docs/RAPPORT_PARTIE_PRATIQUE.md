# Rapport pratique : AI-Fog

**Réalisé par :** El Fankari Mohamed · Ayoub Elebbar  
**Encadré par :** Bakraouy Zineb

## 1. Problématique

Dans une architecture Fog–Cloud, le placement des tâches détermine la latence, la charge réseau et le respect des échéances. Le cloud offre une forte capacité mais une latence élevée ; les nœuds Fog sont proches des capteurs mais contraints en CPU, RAM, disponibilité, confiance et risque de panne.

**Question centrale :** des modèles de décision spécialisés (comme **Gemini Decision 1** ou **Jev**) peuvent-ils égaler ou dépasser les stratégies déterministes pour le délestage Fog–Cloud, et quel est l'apport concret d'un modèle de décision par rapport à une heuristique classique ?

> **Note de démarche :** l'appel API externe (`gemini-decision-1`) sert ici de **preuve de concept** (la latence API est donc mesurée séparément de la complétion simulée). À terme, le modèle de décision a vocation à être **déployé directement en périphérie (Edge)** pour adapter dynamiquement le délestage à des critères que les heuristiques classiques ignorent (risque de panne, équilibrage de charge, consommation énergétique).

---

## 2. Objectifs

- Construire une simulation reproductible sous **iFogSim2** avec 3 nœuds Fog (`fog-a`, `fog-b`, `fog-c`), 1 Cloud et 4 classes de tâches hétérogènes.
- Appliquer un **filtre déterministe de contraintes dures** (CPU, RAM, délai, disponibilité, confiance) avant toute décision IA.
- Sécuriser la voie IA via une **passerelle locale mTLS** (`/v1/decision` et `/v1/plan`) isolant la clé API du simulateur.
- Comparer **6 stratégies** sur des graines identiques : `cloud`, `heuristic`, `ai` (par tâche), `local-search`, `oracle` et `ai-global`.
- Évaluer la qualité du placement, le coût de latence du prototype API et l'adaptation par _prompt_ (ex. évitement de nœud à haut `failure_risk`).

---

## 3. Architecture

Le placement s'exécute une fois au démarrage de l'application via `ModulePlacement` (`TaskPlacementPolicy`).

```mermaid
flowchart LR
    S[4 flux IoT] --> F[Filtre dur<br/>CPU, RAM, délai, confiance, dispo]
    F --> D{Stratégie}
    D -->|cloud / heuristic| L1[Placement par module]
    D -->|local-search / oracle| G1[GlobalPlanner déterministe]
    D -->|ai / ai-global| GW[Passerelle mTLS locale<br/>127.0.0.1]
    GW -->|/v1/decision ou /v1/plan| GM[Gemini Decision 1]
    GM -->|choix validé| GW
    GW --> P[ModulePlacement iFogSim2]
    L1 --> P
    G1 --> P
    P --> N[Fog A · Fog B · Fog C · Cloud]
    N --> CSV[CSVs & Interface Web]
```

### Topologie et charge simulée

| Nœud    |         CPU |       RAM | Bande passante | Latence |                   Risque base |
| ------- | ----------: | --------: | -------------: | ------: | ----------------------------: |
| `fog-a` |  2 500 MIPS |  2 048 Mo |    100 000 o/s |   20 ms |                           4 % |
| `fog-b` |  1 800 MIPS |  1 536 Mo |     60 000 o/s |   60 ms | 7 % (`82 %` en `high-risk-b`) |
| `fog-c` |  2 000 MIPS |  1 536 Mo |     80 000 o/s |   35 ms |                           3 % |
| `cloud` | 12 000 MIPS | 16 384 Mo |  1 000 000 o/s |    0 ms |                           1 % |

| Tâche      | Source  |        CPU |    RAM |   Données | Délai max | Contrainte                 |
| ---------- | ------- | ---------: | -----: | --------: | --------: | -------------------------- |
| `small`    | `fog-c` |   300 MIPS | 256 Mo |   2 048 o |  2 000 ms | Standard                   |
| `compute`  | `fog-b` | 1 500 MIPS | 768 Mo |   4 096 o | 30 000 ms | Calcul intensif            |
| `deadline` | `fog-a` |   500 MIPS | 256 Mo |   1 024 o |  1 500 ms | Délai strict               |
| `data`     | `fog-b` |   600 MIPS | 512 Mo | 200 000 o |  7 000 ms | **Sensible** (nœud fiable) |

### Stratégies comparées

- **`cloud` / `heuristic`** : baselines par module (tout au cloud ou plus faible temps estimé local).
- **`ai` (par tâche)** : appel Gemini par module (`/v1/decision`) parmi les candidats valides.
- **`local-search` / `oracle`** : optimiseurs globaux déterministes sur les 4 tâches (`local-search` par amélioration locale, `oracle` par énumération exhaustive).
- **`ai-global`** : énumération des plans complets admissibles par `GlobalPlanner`, puis choix unique par Gemini (`/v1/plan`).

### Sécurité mTLS et passerelle de décision (Pourquoi et Comment)

- **Pourquoi :** isoler `GEMINI_API_KEY` hors de la JVM du simulateur, empêcher tout client non authentifié d'appeler la passerelle locale, et garantir qu'aucune réponse du modèle ne contourne les contraintes CPU, RAM, délai, confiance et disponibilité.
- **Comment :**
  1. `scripts/prepare-security.ps1` génère des certificats auto-signés locaux dans `.security/` (ignoré par Git).
  2. `scripts/run.ps1` lance la passerelle Java (`DecisionGatewayMain`, `HttpsServer` lié uniquement à `127.0.0.1`), lui confie `GEMINI_API_KEY` et **supprime la clé** de l'environnement du simulateur.
  3. Le simulateur (`SecureDecisionEngineClient` / `SecureGlobalDecisionEngineClient`) s'authentifie par **TLS mutuel (mTLS, TLSv1.3/TLSv1.2)** avec certificat client (`needClientAuth = true`).
  4. `SecureDecisionGateway` applique un **pare-feu applicatif** sur `/v1/decision` et `/v1/plan` (POST + `application/json`, taille bornée, limite à 30 req/min, validation stricte du schéma JSON, liste blanche des nœuds, revérification des contraintes et journalisation dans `security-audit.csv` sans exposer les secrets) avant d'appeler Gemini en HTTPS.
  5. _Périmètre :_ ce mTLS protège la frontière locale orchestrateur–passerelle ; les liens Fog/Cloud simulés dans iFogSim2 restent des abstractions sans chiffrement réseau.

---

## 4. Résultats

### Campagne principale appariée (6 scénarios × 3 graines = 18 runs/stratégie)

Données issues de `results/global-comparison-aligned` (90 runs) et `results/global-comparison-ai` (18 runs pour `ai` par tâche) ; **72/72 décisions `ai-global` valides**.

| Stratégie        | Complétion sim. (ms) | Délais respectés (%) | Réseau (unités/s) | Latence API (ms) |
| ---------------- | -------------------: | -------------------: | ----------------: | ---------------: |
| `cloud`          |              4 411,5 |               79,5 % |           1 693,8 |              0,0 |
| `heuristic`      |              3 080,4 |               87,2 % |           1 465,8 |              0,0 |
| `ai` (par tâche) |              3 080,4 |               87,2 % |           1 465,8 |            680,1 |
| `local-search`   |              1 539,3 |               92,9 % |             243,8 |              0,0 |
| `oracle`         |              1 539,3 |               92,9 % |             243,8 |              0,0 |
| `ai-global`      |          **1 539,3** |           **92,9 %** |         **243,8** |          1 577,5 |

![Comparaison globale des 6 stratégies](images/chart_global_summary.png)

![Temps moyen de complétion par scénario](images/chart_by_scenario.png)

![Sensibilité au prompt sur l'IA globale](images/chart_prompt_sensitivity.png)

### Interface web de démonstration

![Vue résultats de l'interface web AI-Fog](images/ui-results.png)

- **Campagne historique de validation (`results/final-statistical-comparison`) :** une première campagne de 27 runs a utilisé le repli heuristique forcé (`-ForceAiFallback`, supprimé depuis) pour valider la reproductibilité du pipeline sans appel Gemini.

---

## 5. Discussions

- **Formulation globale vs par tâche :** l'`ai` par tâche reproduit le piège glouton de `heuristic` (`3 080,4 ms`). En vision globale (`ai-global`), Gemini Decision 1 réduit la complétion simulée de **50,0 %** (`3 080,4 → 1 539,3 ms`) et le trafic réseau de **83,4 %** (`1 465,8 → 243,8 u/s`), égalant `oracle` sur **18/18 runs**.
- **Pourquoi `local-search` égale ou bat l'IA sur les métriques brutes :** sur un espace restreint (4 tâches × 4 nœuds), `local-search` atteint déjà l'optimum statique avec **0 ms** de latence. Le surcoût de **1 577,5 ms** observé sur `end_to_end_avg_ms` provient de l'appel HTTP distant utilisé comme preuve de concept ; un déploiement cible **en périphérie (Edge)** remplacerait cette latence réseau par un faible coût de calcul local.
- **Apport réel d'un modèle de décision (critères adaptatifs) :** contrairement aux algorithmes déterministes figés sur la seule latence estimée, le modèle de décision s'adapte par simple _prompt_ à des contraintes métier évolutives : évitement de `fog-b` lorsque son `failure_risk` atteint **82 %** (`high-risk-b`), équilibrage de charge (`results/global-comparison`), ou future optimisation énergétique.
- **Limites actuelles du simulateur :** placement statique au démarrage (`ModulePlacement`), unités réseau abstraites dans iFogSim2, absence de pannes matérielles simulées (ce qui pénalise en latence l'évitement d'un nœud risqué sans gain mesuré), et sécurité mTLS limitée au lien local orchestrateur–passerelle.
