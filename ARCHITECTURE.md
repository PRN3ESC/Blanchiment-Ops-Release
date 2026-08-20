# ASN — Architecture

> Application de messagerie chiffrée bi-canal : **Data/WiFi** (messagerie riche) et
> **LoRa** (mesh autonome, texte/balises quand il n'y a plus de réseau).
> Une seule identité, un seul chiffrement bout-en-bout, deux transports.

Statut : **squelette / conception initiale**. Le code Kotlin n'est pas encore compilé
(pas de SDK Android dans l'environnement de génération).

---

## 1. Principes directeurs

1. **Une identité, deux canaux.** Les clés E2E (Signal Protocol) sont partagées.
   Un message est la même *enveloppe applicative* qu'il parte par data ou par LoRa ;
   seul le *transport* diffère.
2. **Ne jamais réinventer la crypto.** Chiffrement délégué à `libsignal`
   (Double Ratchet, X3DH, forward secrecy). ASN ne fait *aucune* primitive crypto maison.
3. **Le transport est une abstraction.** `Transport` est une interface. `data` et `lora`
   en sont deux implémentations interchangeables. Le routage choisit le canal.
4. **Dégradation gracieuse.** Média/appels/vocaux = data uniquement. En perte de réseau,
   bascule automatique vers texte/position via LoRa. L'UI indique le canal effectif.
5. **LoRa = citoyen de seconde classe en débit, de première classe en résilience.**
   Contraintes fortes (MTU, duty cycle, airtime) traitées dans une couche dédiée.

---

## 2. Vue d'ensemble

```
┌──────────────────────────────────────────────────────────────┐
│                        app (UI Compose)                       │
│   conversations · appels · média · réglages · état du canal   │
└───────────────┬──────────────────────────────┬───────────────┘
                │                               │
        ┌───────▼────────┐             ┌────────▼────────┐
        │  core-crypto   │             │  MessageRouter  │
        │  (libsignal)   │◄────clés────│  choix du canal │
        └───────┬────────┘             └───┬─────────┬───┘
                │  chiffre/déchiffre        │         │
                │  l'enveloppe applicative  │         │
        ┌───────▼────────┐         ┌────────▼───┐ ┌───▼─────────────┐
        │   core-model   │         │ transport- │ │ transport-lora  │
        │  Message,      │         │   data     │ │ framing +       │
        │  Envelope,     │         │ (WebSocket │ │ fragmentation + │
        │  Contact, …    │         │  relais)   │ │ BLE/USB serial  │
        └────────────────┘         └─────┬──────┘ └───────┬─────────┘
                                         │                │
                                   ┌─────▼─────┐   ┌──────▼───────────┐
                                   │  Relais   │   │  Module LoRa     │
                                   │  serveur  │   │  ESP32/STM32 +   │
                                   │ (offline, │   │  SX127x/SX1262   │
                                   │  push)    │   │  (firmware ASN)  │
                                   └───────────┘   └──────────────────┘
```

### Modules Gradle

| Module            | Rôle                                                                 |
|-------------------|----------------------------------------------------------------------|
| `app`             | UI Jetpack Compose, navigation, DI, gestion du cycle de vie.         |
| `core-model`      | Modèles de domaine purs (Kotlin, sans dépendance Android).           |
| `core-crypto`     | Wrapper `libsignal` : identité, stores, sessions, chiffrement.       |
| `transport-api`   | Interface `Transport`, `MessageRouter`, types communs.               |
| `transport-data`  | Client relais data/WiFi (WebSocket + file offline + push).           |
| `transport-lora`  | Framing binaire compact, fragmentation, lien BLE/USB vers le module. |
| `firmware/`       | (Plus tard, hors Gradle) firmware ESP32/STM32 du module LoRa.        |

---

## 3. Chiffrement (core-crypto)

- **Bibliothèque** : `org.signal:libsignal-android` (Signal Protocol officiel).
- **Établissement de session** : X3DH via *prekey bundles*.
  - Sur data : bundles récupérés via le relais.
  - Sur LoRa : bundles échangés à l'appairage (QR code hors-bande recommandé pour
    l'appairage initial afin d'éviter d'envoyer un gros PreKeyBundle par LoRa).
- **Session courante** : Double Ratchet. Forward secrecy + post-compromise security.
- **Stores** : `IdentityKeyStore`, `PreKeyStore`, `SignedPreKeyStore`, `SessionStore`
  persistés en base locale chiffrée (SQLCipher).
- **Frontière importante** : `core-crypto` chiffre l'**enveloppe applicative sérialisée**
  (le *plaintext* Signal = corps du message ASN). Le résultat (ciphertext Signal) est
  ensuite remis tel quel au transport. Le transport ne voit jamais le clair.

### Budget d'octets (le point dur)

| Élément                                   | Taille approx. |
|-------------------------------------------|----------------|
| Payload LoRa utile (SX1262, après entêtes)| ~200–230 o     |
| Overhead `SignalMessage` (session établie)| ~50–70 o       |
| Overhead `PreKeySignalMessage` (X3DH)     | ~250–350 o     |
| → texte court "ok" chiffré                 | ~90–110 o (1 paquet) |
| → message de session initiale             | plusieurs paquets → **fragmentation** |

Conséquence : l'appairage/établissement de session initiale se fait de préférence
**sur data ou hors-bande (QR)**. Sur LoRa, on privilégie l'échange une fois la session
établie, avec fragmentation pour les cas qui débordent.

---

## 4. Enveloppe applicative (core-model)

Le *plaintext* chiffré par Signal est une enveloppe sérialisée compacte (protobuf) :

```
AsnEnvelope {
  version    : uint8
  type       : TEXT | VOICE | MEDIA_REF | LOCATION | RECEIPT | CONTROL
  timestamp  : uint64 (ms)
  messageId  : bytes(16)        # UUID
  body       : bytes            # selon type
}
```

- `TEXT` : UTF-8 (compressé si utile côté LoRa).
- `MEDIA_REF` : **référence** (hash + URL relais + clé), jamais l'octet média sur LoRa.
  Le média lui-même transite uniquement par data.
- `LOCATION` : lat/lon encodés compacts (adapté LoRa/balises).
- `RECEIPT` / `CONTROL` : accusés, typing, rotation de clés, etc.

Un même `AsnEnvelope` peut donc être routé data **ou** LoRa (si sa taille chiffrée le permet).

---

## 5. Transport (transport-api)

```kotlin
interface Transport {
    val type: TransportType                 // DATA | LORA
    fun isAvailable(): Boolean              // réseau up ? module LoRa lié ?
    suspend fun send(packet: CipherPacket): SendResult
    val inbound: Flow<CipherPacket>         // ciphertext reçus
}
```

- `CipherPacket` = { destinataire (NodeId/adresse), ciphertext Signal, métadonnées mini }.
- `MessageRouter` décide **DATA vs LORA** :
  1. type de contenu (média/appel ⇒ DATA obligatoire),
  2. disponibilité (`isAvailable`),
  3. préférence utilisateur / mode « hors-réseau ».
- Idempotence : `messageId` déduplique quand un message part par les deux canaux
  (mode redondant possible en zone incertaine).

---

## 6. Canal Data (transport-data)

- Client **WebSocket** persistant vers un relais.
- Le relais est **aveugle au contenu** (E2E) : il route, stocke pour livraison différée,
  déclenche le push (FCM) quand l'appli est en arrière-plan.
- **Appels** : signaling WebRTC via le relais, média SRTP pair-à-pair (data uniquement).
- **Média/vocaux** : upload chiffré (clé par pièce jointe) vers un blob store ; le message
  ne porte qu'une `MEDIA_REF`.

---

## 7. Canal LoRa (transport-lora)

### 7.1 Lien téléphone ↔ module

- **BLE** (principal) : GATT service ASN, caractéristiques TX/RX + notif d'état.
- **USB serial** (secours/atelier) : protocole ligne/COBS.
- Le module exécute le **firmware ASN** (SX127x/SX1262), gère la radio et le mesh.

### 7.2 Framing binaire compact

Chaque fragment sur l'air :

```
LoraFrame {
  ver:4b | flags:4b        # flags: FIRST, LAST, ACK_REQ, ...
  srcNode : uint32         # ID de nœud court (pas la clé publique)
  dstNode : uint32         # 0xFFFFFFFF = broadcast
  msgId   : uint16         # identifiant de message (réassemblage)
  fragIdx : uint8          # index de fragment
  fragCnt : uint8          # nombre total de fragments
  payload : bytes(≤ MTU-entête)
  crc     : uint16
}
```

- **Fragmentation** : le ciphertext Signal est découpé pour tenir dans le payload utile ;
  réassemblage côté récepteur via `(srcNode, msgId, fragCnt)`.
- **Adressage** : `NodeId` (4 o) ⇆ identité Signal résolus par une table locale
  d'appairage. Le mapping NodeId↔clé n'est jamais diffusé en clair.
- **Fiabilité** : ACK applicatif optionnel (`ACK_REQ`), retransmission avec backoff,
  respect du **duty cycle** (863–870 MHz EU) et de l'airtime (choix SF/BW).
- **Mesh / relais** : store-and-forward géré par le firmware (routage par sauts,
  déduplication par `(srcNode,msgId)`). La couche Android reste agnostique du routage.

### 7.3 Simulateur

`transport-lora` fournit un `SimulatedLoraTransport` (perte, latence, MTU configurables)
pour développer et tester la fragmentation/réassemblage sans matériel.

---

## 8. Persistance & sécurité locale

- Base **SQLCipher** (clé dérivée d'un secret déverrouillé par l'utilisateur).
- Stockage des sessions Signal, contacts, table NodeId, historique.
- Aucun secret en clair sur disque ; clés en mémoire uniquement le temps utile.

---

## 9. Ce qui reste à décider

- [ ] Bande/région radio par défaut (EU868 supposé).
- [ ] Format d'appairage initial (QR hors-bande recommandé).
- [ ] Modèle de relais : auto-hébergé vs fédéré.
- [ ] Politique multi-device (un seul appareil par identité au départ ?).
- [ ] Nom définitif du produit (« ASN » provisoire).

---

## 10. Feuille de route indicative

1. **Fondation** : modules, modèle, interface transport, simulateur LoRa. *(en cours)*
2. **Crypto** : intégration libsignal, appairage QR, session 1-à-1.
3. **LoRa réel** : firmware ESP32 + lien BLE + fragmentation bout-en-bout.
4. **Data** : relais WebSocket, offline, push.
5. **Messagerie riche** : média, vocaux, accusés.
6. **Appels** : WebRTC sur data.
7. **Mesh multi-sauts**, durcissement, audits.
