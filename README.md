# TP26 — Microservice observable & résilient

Deux microservices : `pricing-service` (peut tomber en panne à la demande) et `book-service` (MySQL + Resilience4j + 3 instances Docker).

## Architecture

```
book-service-1 :8081 ┐
book-service-2 :8083 ├─> MySQL (bookdb)  +  pricing-service :8082
book-service-3 :8084 ┘
```

## Observabilité

![Health détaillée](docs/02-health-details.png)

`/actuator/health` expose `db`, `diskSpace`, `livenessState`, `readinessState`, `ping`.

![Circuit breaker](docs/03-circuitbreaker.png)

`/actuator/circuitbreakers` : `bufferedCalls: 4`, `failedCalls: 3`, seuil `50.0%`, état `CLOSED`.

## Multi-instances : base partagée

![Liste partagée](docs/01-shared-db.png)

```
POST :8081/api/books {"title":"Dune","author":"Herbert","stock":3}  → 201
GET  :8083/api/books  → [{"id":1,"title":"Dune",...,"stock":3}]
GET  :8084/api/books  → [{"id":1,"title":"Dune",...,"stock":3}]
```

![Instance](docs/04-instance-2.png)

Trois hostnames distincts : `bf2166b443ce`, `d1f7e6ce7230`, `af08ce3f805a` — tous sur `internalPort=8081`.

## Scénarios validés en réel

### 1. Verrou DB : pas de sur-vente

6 emprunts répartis sur les 3 instances, stock initial `3` :

| Instance | Résultat |
|---|---|
| `:8081` | `stockLeft: 2` |
| `:8083` | `stockLeft: 1` |
| `:8084` | `stockLeft: 0` |
| `:8083` | **HTTP 409** `{"error":"No copies left"}` |
| `:8081` | **HTTP 409** |
| `:8084` | **HTTP 409** |

Stock final : `0`. Sans `PESSIMISTIC_WRITE`, plusieurs instances décrémenteraient en parallèle.

### 2. Résilience : pricing arrêté

```bash
docker compose stop pricing-service
POST :8081/api/books/2/borrow
→ {"id":2,"title":"Foundation","stockLeft":4,"price":0.0}
```

L'emprunt **réussit quand même**, `price: 0.0` (fallback). Après `docker compose start pricing-service`, `price: 60.0`.

## Tests

- `pricing-service` : 4 tests (health, readiness, prix stable, panne forcée)
- `book-service` : 9 tests dont **concurrence** : 10 threads sur un stock de 4 → exactement 4 succès et 6 rejets

```bash
mvn test    # dans chaque service
```

## Lancer

```bash
docker build --network=host -t zaka47/pricing-service ./pricing-service
docker build --network=host -t zaka47/book-service:1 ./book-service
docker tag zaka47/book-service:1 zaka47/book-service:2
docker tag zaka47/book-service:1 zaka47/book-service:3
docker compose up -d
```

## Points durs rencontrés

- **Build Docker sans DNS** : `Temporary failure in name resolution` sur `repo.maven.apache.org` → `docker build --network=host`.
- **Compose nomme les images par service** (`projet-book-service-1:latest`) → ajout d'un `image:` explicite dans le compose, sinon `No such image`.
- **`site surefire` et exception du contrôleur** : `MockMvc` relance l'exception au lieu de produire un 500 → le test vérifie la cause dans la chaîne, pas le code HTTP.
- **Fallback jamais appelé** si la signature ne contient pas le `Throwable` en dernier paramètre.
- **`localhost` dans un conteneur = le conteneur lui-même** : d'où `pricing.base-url: http://pricing-service:8082` et `jdbc:mysql://mysql:3306` dans le profil `docker`.
- **Toujours définir les timeouts `RestTemplate`** (1s connect / 2s read), sinon les threads s'épuisent quand pricing est lent.
