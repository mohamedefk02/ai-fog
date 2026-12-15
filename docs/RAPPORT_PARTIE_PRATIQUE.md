# Rapport pratique — AI-Fog

## Problématique

Dans un environnement Fog–Cloud, l’emplacement d’exécution d’une tâche influence son temps de réponse, le trafic réseau et l’utilisation des ressources. Le cloud dispose de davantage de capacité, mais se trouve plus loin des objets connectés. Les nœuds Fog peuvent réduire la latence, mais leurs ressources sont limitées et un nœud peut être indisponible ou ne pas être autorisé à traiter une tâche sensible.

La problématique étudiée est donc la suivante : **comment choisir, pour chaque classe de charge de travail, entre deux nœuds Fog et le cloud en respectant les contraintes de CPU, de mémoire, de réseau, de délai et de confiance ?** Le projet examine si une décision assistée par IA peut améliorer le placement par rapport à une stratégie cloud seule et à une heuristique déterministe, en particulier lorsque l’IA choisit une affectation globale de toutes les classes plutôt qu’un nœud par tâche.

## Objectifs

- Construire une simulation Fog–Cloud reproductible avec iFogSim2, deux nœuds Fog et un cloud.
- Représenter plusieurs profils de tâches ayant des besoins en calcul, mémoire, volume de données et délai différents.
- Exclure toute destination indisponible ou insuffisamment dimensionnée, et n’autoriser les tâches sensibles que sur des nœuds de confiance.
- Comparer les stratégies cloud seule, heuristique gloutonne, IA par tâche, recherche locale, oracle et IA globale dans des conditions identiques.
- Mesurer le temps d’achèvement, le respect des délais, l’utilisation réseau et les ressources moyennes mesurées pendant la simulation.
- Enregistrer les décisions, les temps de réponse de l’IA et les éventuelles erreurs afin de distinguer une décision réellement produite par le modèle d’une décision déterministe.

## Architecture

La simulation utilise iFogSim2 et son point d’extension `ModulePlacement`. Le placement est décidé au lancement de l’application pour chaque classe de charge de travail. Les capteurs génèrent ensuite des instances de tuples qui sont exécutées par le module placé et acheminées vers un actionneur. Le projet ne déplace donc pas chaque tuple individuellement pendant l’exécution.

```mermaid
flowchart LR
    A[Capteurs et tâches] --> B[Application iFogSim2]
    B --> C[État de la tâche et des nœuds]
    C --> D[Filtre de contraintes<br/>CPU, RAM, délai, confiance, disponibilité]
    D --> E{Stratégie de placement}
    E -->|cloud| F[Cloud seul]
    E -->|heuristique / recherche locale / oracle| G[GlobalPlanner déterministe]
    E -->|IA par tâche ou IA globale| H[Decision Gateway<br/>mTLS local]
    H -->|/v1/decision ou /v1/plan| X[Gemini Decisions API]
    X -->|choix| H
    H -->|réponse invalide ou erreur| Z[Interrompre avec erreur]
    E -->|aucun nœud admissible| I[Différer]
    F --> J[ModulePlacement iFogSim2]
    G --> J
    H --> J
    J --> K[Fog A / Fog B / Cloud]
    K --> L[Mesures CSV]
    L --> M[Analyse Python et graphiques]
```

La topologie comprend les ressources suivantes :

| Nœud | CPU | RAM | Liaison montante initiale | Rôle |
|---|---:|---:|---:|---|
| Fog A | 2 500 MIPS | 2 048 Mo | 100 000 octets/s, latence vers le cloud de 20 ms | Nœud Fog proche |
| Fog B | 1 800 MIPS | 1 536 Mo | 60 000 octets/s, latence vers le cloud de 60 ms | Capacité et liaison différentes; lien variable |
| Cloud | 12 000 MIPS | 16 384 Mo | 1 000 000 octets/s | Centre distant à capacité supérieure |

Quatre profils sont simulés : tâche légère, calcul intensif, tâche à délai strict et tâche transportant des données sensibles. Les profils définissent le CPU et la mémoire requis, la taille des données, le délai maximal, le nœud source et, pour les données sensibles, l’exigence de confiance.

Le filtre de contraintes s’exécute indépendamment du modèle. Il élimine les nœuds indisponibles, non fiables pour une tâche sensible, insuffisamment dimensionnés en CPU ou RAM, ou dont le temps d’achèvement estimé dépasse le délai. Si aucun candidat ne reste, la décision est `defer`. Le modèle ne reçoit que les destinations admissibles et sa réponse est validée avant le placement.

Le nom du modèle utilisé est **Gemini Decision 1** et son identifiant exact dans les requêtes API est `gemini-decision-1`; l’API de choix est la **Gemini Decisions API**. Cet identifiant est confirmé par la [documentation officielle de Google](https://aistudio.google.com/docs/decisions-api) et l’[annonce du modèle](https://blog.google/innovation-and-ai/technology/developers-tools/gemini-decisions-api/).

Les stratégies comparées sont :

- **Cloud seule** : choisir le cloud s’il passe les contraintes communes; sinon différer.
- **Heuristique gloutonne** : placer chaque classe de charge, dans l’ordre, sur le candidat admissible ayant le temps d’achèvement estimé le plus faible.
- **IA par tâche (`ai`)** : demander à Gemini de choisir parmi les actions admissibles pour chaque classe; toute absence de clé, erreur, délai dépassé ou réponse invalide interrompt l’exécution. Aucun repli heuristique n’est utilisé.
- **Recherche locale (`local-search`)** : partir de l’affectation gloutonne puis appliquer des déplacements et échanges améliorants jusqu’à l’optimum local.
- **Oracle (`oracle`)** : énumérer toutes les affectations complètes admissibles et retenir celle dont le temps estimé total est minimal. C’est une borne déterministe, pas une méthode IA.
- **IA globale (`ai-global`)** : énumérer les affectations complètes admissibles, les transmettre à Gemini en un seul appel et appliquer l’affectation choisie. La passerelle valide chaque option avant l’appel; le modèle ne peut pas produire un placement hors de cette liste.

Les stratégies `local-search` et `oracle` sont déterministes et ne nécessitent pas de clé. Elles séparent l’effet de la formulation globale de l’effet du choix par un LLM.

Les scénarios modifient la capacité des nœuds Fog, leur disponibilité ou leur confiance, la latence et la bande passante de Fog B, ou la fréquence d’arrivée des tâches. Le scénario `no-feasible` rend tous les nœuds indisponibles afin de vérifier le report explicite des tâches.

## Résultats

La campagne principale comprend **27 simulations** : trois stratégies, trois scénarios (`baseline`, `congested`, `untrusted-b`) et trois graines par scénario. Pour chaque scénario, les stratégies utilisent la même graine. Le tableau présente la moyenne et l’écart-type observés sur les trois répétitions. Le CPU et la RAM sont échantillonnés chaque seconde simulée puis moyennés sur les hôtes et les échantillons; chaque exécution comporte 179 échantillons. Les valeurs sont des moyennes pendant l’exécution, pas des instantanés à l’arrêt. Les décisions IA de cette campagne ont toutes utilisé le repli heuristique, et non Gemini; les appels externes étaient désactivés par `-ForceAiFallback`.

| Scénario | Stratégie | Temps moyen d’achèvement (ms), moyenne ± écart-type | Respect des délais (%), moyenne ± écart-type | Réseau iFogSim (unités/s) | CPU moyen (%) | RAM moyenne (%) |
|---|---|---:|---:|---:|---:|---:|
| baseline | Cloud seule | 3 584 ± 492 | 81,46 ± 3,44 | 1 194,47 | 23,46 | 3,65 |
| baseline | Heuristique | 3 032 ± 234 | 86,44 ± 10,14 | 1 146,00 | 63,94 | 26,04 |
| baseline | IA avec repli heuristique | 3 032 ± 234 | 86,44 ± 10,14 | 1 146,00 | 63,94 | 26,04 |
| congested | Cloud seule | 7 631 ± 348 | 74,93 ± 3,88 | 3 119,62 | 23,46 | 3,65 |
| congested | Heuristique | 5 419 ± 335 | 78,76 ± 9,87 | 3 023,78 | 57,67 | 26,04 |
| congested | IA avec repli heuristique | 5 419 ± 335 | 78,76 ± 9,87 | 3 023,78 | 57,67 | 26,04 |
| untrusted-b | Cloud seule | 3 584 ± 492 | 81,46 ± 3,44 | 1 194,47 | 23,46 | 3,65 |
| untrusted-b | Heuristique | 3 032 ± 234 | 86,44 ± 10,14 | 1 146,00 | 63,94 | 26,04 |
| untrusted-b | IA avec repli heuristique | 3 032 ± 234 | 86,44 ± 10,14 | 1 146,00 | 63,94 | 26,04 |

![Comparaison du temps moyen d’achèvement](../results/final-statistical-comparison/analysis/avg_completion_ms.png)

![Comparaison du respect des délais](../results/final-statistical-comparison/analysis/deadline_satisfaction_pct.png)

La répartition statique enregistrée est de quatre modules sur Cloud avec la stratégie cloud seule et de deux sur Fog A, un sur Fog B et un sur Cloud avec l’heuristique et son repli IA. Il s’agit de modules associés aux classes de charge, pas d’un décompte dynamique des instances de tâches. Les essais de validation séparés confirment que, dans `no-feasible`, les quatre profils reçoivent l’action `defer`. Dans `untrusted-b`, Fog B est absent de la liste des actions admissibles pour la tâche sensible. Aucun écartement de contrainte n’a été enregistré dans la campagne principale. CPU/RAM sont des moyennes temporelles issues de 179 relevés par exécution, et non des instantanés finaux.

**Essai Gemini distinct — non inclus dans la campagne statistique ci-dessus.** Une exécution `ai / baseline / run 1 / seed 42` a utilisé le modèle `gemini-decision-1`. Les quatre réponses ont été valides et aucune n’a utilisé le repli :

| Profil de tâche | Destination choisie par Gemini | Temps de réponse (ms) | Réponse valide | Repli |
|---|---|---:|---|---|
| small | Fog A | 899,183 | oui | non |
| compute | Fog B | 379,804 | oui | non |
| deadline | Fog A | 402,644 | oui | non |
| data | Cloud | 413,400 | oui | non |
| **Moyenne** | — | **523,758** | **4/4** | **0/4** |

Ces valeurs sont conservées séparément dans `results/live-gemini-baseline/decisions.csv` (extrait vérifié du journal UI). Pour ce même scénario et cette même graine, `results/live-gemini-baseline/metrics.csv` donne 3 273,5616 ms de temps moyen simulé d’achèvement, 523,7578 ms de temps moyen de décision et une estimation de bout en bout de 3 797,3195 ms.

**Comparaison Gemini en direct — campagne distincte.** Une comparaison appariée a été réalisée dans `congested` et `untrusted-b`, avec trois graines (42, 43 et 44) et les trois stratégies, soit 18 simulations supplémentaires. Gemini (`gemini-decision-1`) a produit 24 choix valides sans repli. Dans les deux scénarios, il a choisi Fog A pour `small` et `deadline`, Fog B pour `compute`, et Cloud pour `data`, comme l’heuristique.

| Scénario | Stratégie | Achèvement moyen (ms) | Délais respectés (%) | Réseau iFogSim (unités/s) | Décision moyenne (ms) | Estimation bout en bout (ms) |
|---|---|---:|---:|---:|---:|---:|
| congested | Cloud seule | 7 631,006 | 74,928 | 3 119,616 | 0 | 7 631,006 |
| congested | Heuristique | 5 419,255 | 78,762 | 3 023,777 | 0 | 5 419,255 |
| congested | Gemini | 5 419,255 | 78,762 | 3 023,777 | 518,137 | 5 937,393 |
| untrusted-b | Cloud seule | 3 584,452 | 81,458 | 1 194,469 | 0 | 3 584,452 |
| untrusted-b | Heuristique | 3 032,294 | 86,435 | 1 145,999 | 0 | 3 032,294 |
| untrusted-b | Gemini | 3 032,294 | 86,435 | 1 145,999 | 537,058 | 3 569,353 |

Sur les 24 décisions Gemini, le temps de réponse moyen est de **527,598 ms**. Les données sont dans `results/live-ai-final`. L’essai initial de quatre décisions (moyenne **523,758 ms**) reste séparé dans `results/live-gemini-baseline` et n’est pas fusionné avec ces statistiques.

**Comparaison globale — campagne distincte et résultat principal.** Une campagne appariée couvre six scénarios (`baseline`, `congested`, `untrusted-b`, `high-load`, `scarce`, `fog-a-down`) et les graines 42 à 44. `results/global-comparison-aligned` contient `cloud`, `heuristic`, `local-search`, `oracle` et `ai-global` (90 exécutions); `results/global-comparison-ai` contient `ai` sur la même grille (18 exécutions). Les **72 décisions `ai-global` sont toutes valides**. Le temps de décision est enregistré séparément et exclu du temps d’achèvement ci-dessous : le tableau compare donc la qualité du placement, pas la latence de l’API.

| Stratégie | Achèvement moyen (ms) | Délais respectés (%) | Réseau iFogSim (unités/s) | Décision moyenne (ms) |
|---|---:|---:|---:|---:|
| cloud | 4 411,5 | 79,5 | 1 693,8 | 0,0 |
| heuristique | 3 080,4 | 87,2 | 1 465,8 | 0,0 |
| ia par tâche | 3 080,4 | 87,2 | 1 465,8 | 680,1 |
| recherche locale | 1 539,3 | 92,9 | 243,8 | 0,0 |
| oracle | 1 539,3 | 92,9 | 243,8 | 0,0 |
| ia globale | **1 539,3** | **92,9** | **243,8** | 1 577,5 |

L’IA par tâche a choisi exactement les mêmes destinations que l’heuristique gloutonne dans toutes les exécutions; ses métriques simulées sont donc identiques et elle n’ajoute que du temps de décision. C’est la formulation globale qui change le résultat. `ai-global` a sélectionné l’optimum exhaustif du modèle d’estimation dans **18 des 18 exécutions appariées** : son placement et toutes les métriques rapportées sont identiques à `oracle` et `local-search`. Face à l’heuristique gloutonne, elle gagne 12 exécutions, en égale 6 et n’en perd aucune (gain moyen apparié de 1 541 ms). Globalement, elle réduit le temps moyen d’achèvement de 50,0 % (3 080,4 → 1 539,3 ms) et l’usage réseau de 83,4 % (1 465,8 → 243,8 unités/s), fait passer les tâches achevées de 98,4 à 112,2 et le respect des délais de 87,2 % à 92,9 %. Le prompt énonce explicitement l’objectif : choisir l’affectation complète dont le temps total estimé est minimal. Une version antérieure du prompt, qui pondérait aussi la « charge équilibrée », a produit une affectation différente et non optimale (1 917,4 ms en moyenne, dont 2 965 ms dans `high-load`); elle est conservée dans `results/global-comparison` et illustre la sensibilité au libellé de l’objectif. Les données sont dans `results/global-comparison-aligned/metrics.csv`, `results/global-comparison-aligned/decisions.csv`, `results/global-comparison-ai/metrics.csv` et `results/global-comparison-ai/decisions.csv`; les graphiques sont sous `results/global-comparison-aligned/analysis`.

## Discussions

Dans les trois scénarios mesurés, l’heuristique obtient un temps moyen d’achèvement et une utilisation réseau du moniteur inférieurs à ceux de la stratégie cloud seule. Elle améliore aussi le pourcentage de tâches achevées dans leur délai. L’écart est le plus important sous congestion : le temps moyen d’achèvement passe de 7 631 ms avec le cloud seul à 5 419 ms avec l’heuristique. Ces résultats correspondent à cette topologie et à ces profils; ils ne suffisent pas à établir une supériorité générale.

Les 27 lignes IA de la campagne principale ont toutes utilisé le repli heuristique (12 décisions de repli par scénario); elles ne mesurent pas le modèle externe. La comparaison Gemini séparée dans `congested` et `untrusted-b` confirme l’intégration sur 24 décisions sans repli, mais Gemini a choisi les mêmes destinations que l’heuristique. Le coût moyen de décision (environ 518–537 ms par classe de charge) augmente l’estimation bout en bout. L’essai initial de quatre décisions a également choisi les mêmes destinations et mesuré 523,758 ms de latence moyenne. **Aucune amélioration de performance par rapport à l’heuristique n’est démontrée pour l’IA par tâche.** En revanche, la campagne globale montre qu’une affectation complète choisie par l’IA atteint l’optimum du modèle d’estimation dans 18 exécutions sur 18 et surpasse nettement la politique gloutonne (1 539 ms contre 3 080 ms en moyenne, 92,9 % contre 87,2 % de délais respectés); le gain vient de la formulation globale et d’un objectif de prompt non ambigu.

Le scénario `untrusted-b` produit les mêmes agrégats que `baseline` : la contrainte de confiance retire Fog B des actions de la tâche sensible, mais l’heuristique choisissait déjà le cloud pour cette tâche. Le scénario vérifie donc l’exclusion d’un candidat non fiable sans modifier ici la décision finale.

Les mesures doivent être interprétées avec leurs limites. Le temps de complétion couvre les instances de tuples achevées entre l’émission par le capteur et la livraison à l’actionneur; les tâches encore en attente à l’arrêt ne sont pas incluses dans le dénominateur du respect des délais. Les valeurs CPU/RAM du tableau sont des moyennes temporelles calculées à partir des relevés par seconde et moyennées sur les hôtes; ce ne sont pas des instantanés finaux. La mesure réseau provient du moniteur iFogSim et représente des unités abstraites calculées à partir de la latence et de la taille des tuples, pas un volume réel d’octets transmis.

Enfin, l’IA décide du placement initial des modules par classe de charge, pas de chaque instance de tâche à son arrivée. La confiance et l’indisponibilité appliquées aux nœuds Fog/Cloud restent des contraintes simulées. Pour les décisions IA en direct, un service local distinct protège maintenant les échanges d’orchestration par mTLS et un pare-feu applicatif; iFogSim2 ne chiffre pas les liens Fog/Cloud simulés et n’effectue pas d’inspection générale des paquets. Les scénarios `congested` et `untrusted-b` ont été testés avec Gemini sur des charges et graines appariées. Le canal mTLS a également été vérifié par 17 assertions de sécurité avec des fournisseurs factices, dont le point d’entrée `/v1/plan`, et par deux essais en direct distincts : huit décisions Gemini ont été acceptées, sans repli. Les journaux sont dans `results/security-gateway-live-smoke-final`; ces essais valident le canal sécurisé et ne sont pas intégrés aux comparaisons statistiques. La suite peut augmenter le nombre de répétitions ou étudier une politique qui recalcule le placement après une variation du réseau, tout en gardant explicite la limite actuelle de placement initial par classe.
