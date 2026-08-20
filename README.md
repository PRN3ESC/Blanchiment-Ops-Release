# ASN

Application de messagerie chiffrée bout-en-bout à **deux canaux de transport** :

- **Data / WiFi** — messagerie complète : texte, appels, médias, messages vocaux.
- **LoRa** — réseau d'émetteurs-récepteurs autonome, sans infrastructure :
  texte court, position, balises, quand il n'y a plus de réseau.

Une seule identité, un seul chiffrement (Signal Protocol), deux transports interchangeables.

> **Nom provisoire.** « ASN » est un nom de travail.

## État du projet

Fondation posée : modèle de domaine, abstraction de transport, routage bi-canal,
couche LoRa (framing binaire, fragmentation, réassemblage) — **24 tests au vert** —
et une première interface Compose.

| Module           | État | Contenu                                                        |
|------------------|------|----------------------------------------------------------------|
| `core-model`     | ✅   | Enveloppe applicative, identités, NodeId LoRa                   |
| `transport-api`  | ✅   | Interface `Transport`, `MessageRouter` (choix du canal)         |
| `transport-lora` | ✅   | Framing, fragmentation/réassemblage, transport simulé           |
| `app`            | ✅   | UI Compose : conversations, chat, réglages du canal              |
| `core-crypto`    | 🚧   | Interface définie ; intégration `libsignal` à venir             |
| `transport-data` | ⬜   | Client relais WebSocket                                         |
| `firmware/`      | ⬜   | Firmware ESP32/STM32 + SX127x/SX1262                            |

## Choix techniques

- **Android natif (Kotlin)** — contrôle bas niveau nécessaire pour BLE/USB et le fond de tâche.
- **Module LoRa custom** — ESP32/STM32 + SX127x/SX1262, firmware maison, lien BLE (USB en secours).
- **Signal Protocol (`libsignal`)** — X3DH + Double Ratchet. Aucune crypto maison.

## Deux contraintes qui structurent tout le design

1. **LoRa ne peut pas porter d'appels ni de médias** — le débit est ~1000× trop faible.
   Le routeur l'applique comme une règle dure : un média sans data est déclaré non routable
   plutôt que silencieusement mis en attente.
2. **Un message Signal dépasse le MTU LoRa.** Payload utile ≈ 207 o pour un MTU de 222 ;
   un message d'établissement de session pèse 250–350 o. D'où la couche de
   fragmentation/réassemblage, tolérante au désordre, aux doublons et aux pertes.

Détails complets : **[ARCHITECTURE.md](ARCHITECTURE.md)**.

## L'interface

Trois écrans, volontairement minimalistes :

- **Conversations** — liste, aperçu, et le canal du dernier message.
- **Chat** — bulles, horodatage, et une pastille indiquant par quel canal chaque
  message est passé. Sans data, le bouton média est désactivé *avec sa raison affichée*.
- **Réglages du canal** — politique d'émission (auto / data / LoRa / redondant) et
  deux interrupteurs de simulation pour tester la bascule sans réseau ni radio.

L'UI est branchée sur le **vrai `MessageRouter`** : couper la data dans les réglages
provoque la vraie bascule vers LoRa, et tenter d'envoyer un média sans data produit
le vrai refus du routeur. Les conversations, elles, sont encore en mémoire et le
chiffrement n'est pas branché.

## Build

Ouvrir le projet dans **Android Studio** et lancer le module `app`.

Le wrapper Gradle est inclus, donc pas besoin d'installer Gradle. Les modules de la
fondation sont du Kotlin pur et restent testables en ligne de commande :

```bash
./gradlew :transport-lora:test :transport-api:test
```

Un build complet (`./gradlew build`) requiert désormais le SDK Android, puisque le
module `app` en fait partie.

## Suite

1. Intégrer `libsignal` dans `core-crypto` + appairage par QR code hors-bande.
2. Firmware LoRa et lien BLE réel (le simulateur sert de banc de test).
3. Relais data et messagerie riche, puis appels WebRTC.
