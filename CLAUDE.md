# ASN — contexte pour Claude Code

Ce fichier est lu automatiquement au démarrage d'une session. Il résume ce qui a
déjà été décidé et construit, pour ne pas repartir de zéro.

## Le produit

Messagerie chiffrée bout-en-bout à **deux canaux de transport** :

- **Data / WiFi** — messagerie complète : texte, appels, médias, vocaux.
- **LoRa** — réseau d'émetteurs-récepteurs autonome, sans infrastructure.

Une seule identité, un seul chiffrement, deux transports interchangeables.
« ASN » est un nom de travail.

## Décisions déjà prises (ne pas relitiger sans raison)

| Sujet | Choix |
|---|---|
| Plateforme | **Android natif, Kotlin + Jetpack Compose** |
| Matériel LoRa | **Module custom** ESP32/STM32 + SX127x/SX1262, lien **BLE** (USB en secours) |
| Chiffrement | **Signal Protocol (`libsignal`)** — X3DH + Double Ratchet |
| Crypto maison | **Interdite.** Tout passe par libsignal. |

## Deux contraintes physiques qui structurent le design

1. **Le LoRa ne peut pas porter d'appels ni de médias** — débit ~1000× trop faible.
   C'est physique, pas optimisable. Le modèle est donc : messagerie riche sur data,
   **repli automatique** vers texte/position sur LoRa. `MessageRouter` applique ça
   comme une règle dure : un média sans data est déclaré *non routable* plutôt que
   mis en attente sans espoir.
2. **Un message Signal dépasse le MTU LoRa.** Payload utile ≈ 207 o (MTU 222) ;
   un message d'établissement de session (X3DH) pèse 250–350 o. D'où la couche de
   fragmentation/réassemblage. Corollaire : **l'appairage initial se fait par QR
   code hors-bande**, pas par radio.

## Architecture

```
app (Compose)  →  MessageRouter  →  Transport (interface)
                        │              ├── transport-data  (relais WebSocket)
                        │              └── transport-lora   (framing + BLE)
                        └──────────  core-crypto (libsignal)
                                          └── core-model (AsnEnvelope)
```

`AsnEnvelope` est le *plaintext* que Signal chiffre : identique quel que soit le
canal. Le transport ne voit jamais le clair.

Détails, budget d'octets et format de trame : **ARCHITECTURE.md**.

## État des modules

| Module | État | Contenu |
|---|---|---|
| `core-model` | ✅ | `AsnEnvelope`, `IdentityId`, `NodeId` (4 o) |
| `transport-api` | ✅ | `Transport`, `MessageRouter`, `ChannelPolicy` |
| `transport-lora` | ✅ | Framing, fragmentation/réassemblage, transport simulé |
| `app` | ✅ | UI Compose — **jamais compilée**, voir plus bas |
| `core-crypto` | 🚧 | Interface `AsnCrypto` définie, implémentation à faire |
| `transport-data` | ⬜ | Rien |
| `firmware/` | ⬜ | Rien |

**24 tests au vert** (`transport-lora`, `transport-api`).

## Point d'attention immédiat

Le module `app` a été écrit **sans jamais être compilé** : il a été produit dans un
conteneur distant sans SDK Android. La première compilation dans Android Studio est
donc la vraie vérification — s'attendre à d'éventuelles erreurs de dépendances ou
d'API Compose, et les corriger.

Ce qui n'est pas branché dans l'UI : les conversations sont **en mémoire**, le
chiffrement **n'est pas câblé**, et les transports sont des **stubs**. En revanche
l'UI utilise le **vrai `MessageRouter`** — la bascule data → LoRa et le refus des
médias sont réels.

## Build

Android Studio → ouvrir le projet → run `app`. Wrapper Gradle inclus.

Tests des modules Kotlin purs (sans SDK Android) :

```bash
./gradlew :transport-lora:test :transport-api:test
```

## Conventions

- **Commentaires, doc et UI en français.** Noms de code en anglais.
- Un commentaire explique **pourquoi**, pas ce que fait la ligne.
- Bytecode cible **17** partout.
- Messages de commit : titre à l'impératif, corps expliquant les décisions.
- Pas de secrets, clés ou certificats commités (cf. `.gitignore`).

## Suite prévue

1. `core-crypto` : intégrer libsignal, appairage par QR, session 1-à-1.
2. Firmware LoRa + lien BLE réel (le simulateur sert de banc de test).
3. `transport-data` : relais WebSocket, file offline, push.
4. Messagerie riche (médias, vocaux), puis appels WebRTC.

## Note sur le nom du dépôt

Le dépôt GitHub s'appelle `Blanchiment-Ops-Release` — nom hérité, sans rapport avec
le projet. Tout le code est nommé « ASN ». Un renommage du dépôt serait souhaitable.
