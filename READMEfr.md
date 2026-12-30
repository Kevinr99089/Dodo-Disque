<div align="center">

<img src="docs/icon.png" alt="Icône de Dodo Disque" width="140">

# Dodo Disque

**Endormez votre disque dur USB avant de le débrancher de votre téléphone Android.**

[🇬🇧 English](README.md) · [🇫🇷 Français](READMEfr.md)

⬇️ **[Télécharger la dernière version](https://github.com/Kevinr99089/Dodo-Disk/releases/latest)**

</div>

---

## Pourquoi ?

Quand vous démontez un disque USB sur Android, le système cesse de l'utiliser, mais le moteur peut continuer à tourner. Tirer sur le câble à ce moment-là est une façon brutale d'arrêter un disque mécanique.

Dodo Disque demande au disque d'écrire ce qui reste dans son cache et d'arrêter son moteur, puis le garde éteint jusqu'à ce que vous le débranchiez.

## À quoi ça ressemble

<img src="docs/notification-fr.png" alt="Illustration des trois notifications : disque branché, en attente du démontage, il dort" width="480">

*Illustration : l'apparence exacte dépend de votre téléphone.*

Il n'y a ni icône ni écran. Tout se passe dans une seule notification.

## Fonctionnalités

- **Notification automatique** dès qu'un disque USB est branché, avec un bouton **Éjecter le disque**.
- **Attend Android** : si le disque est encore monté, Dodo Disque attend que vous le démontiez, puis l'éteint tout seul.
- **Garde le disque éteint** : Android ne peut pas reprendre la main et le réveiller tant qu'il est branché.
- **Plusieurs disques** en même temps, chacun avec sa notification.
- **Sans root, sans publicité, sans compte, sans accès à Internet.**
- **46 langues**, choisies selon celle du téléphone.

## Configuration requise

- Android 8.0 ou plus récent.
- Un téléphone ou une tablette compatible USB OTG.
- Un disque ou un boîtier USB compatible avec le protocole standard *Bulk-Only*, ce qui est le cas de la plupart.

## Installation

1. Téléchargez le fichier `.apk` depuis la [page des Releases](https://github.com/Kevinr99089/Dodo-Disk/releases/latest) et installez-le. Aucune icône n'apparaît : c'est normal.
2. Branchez votre disque. Android propose d'ouvrir Dodo Disque : acceptez, et cochez **Toujours** pour ne plus avoir la question avec ce disque.
3. Autorisez les notifications quand l'application le demande.

Pour la désinstaller, allez dans **Paramètres > Applications > Dodo Disque**.

## Utilisation

1. Branchez le disque. La notification apparaît.
2. Quand vous avez terminé, touchez **Éjecter le disque**.
3. Si le disque est encore monté, touchez **Démonter** (ou **Éjecter**) dans la notification USB d'Android. Seul Android a le droit de faire cette étape.
4. Attendez le message **Il dort**, et que le disque ne vibre plus. Vous pouvez alors le débrancher.

Pour réveiller le disque, débranchez-le puis rebranchez-le.

## Bon à savoir

- **Bêta** : l'application a été testée sur très peu de téléphones et de disques. Signalez les problèmes dans l'onglet [Issues](https://github.com/Kevinr99089/Dodo-Disk/issues), avec le texte qui suit « Détail » et le modèle de votre disque ou de votre boîtier.
- **Les clés USB** n'ont pas de moteur et peuvent refuser l'ordre d'arrêt. Dodo Disque vide quand même leur cache et vous dit quand les débrancher.
- **Téléphones avec carte SD** : Android n'indique pas quel stockage est en USB. Dodo Disque attend donc aussi que la carte SD soit démontée.
- **La notification n'apparaît plus ?** Votre téléphone a peut-être mis l'application en veille. Sur Samsung, ajoutez-la aux applications qui ne sont jamais mises en veille.

## Autorisations

| Autorisation | Pourquoi |
| --- | --- |
| Notifications | La notification est toute l'application. |
| Service de premier plan (appareil connecté) | Pour garder le disque éteint jusqu'au débranchement. |
| Modifier l'état du réseau | Android exige une autorisation d'une liste précise pour ce type de service. Dodo Disque ne touche jamais au réseau. |

## Traductions

Les traductions ont été faites avec l'IA et n'ont pas été relues par des personnes dont c'est la langue. Les corrections sont les bienvenues : chaque langue a son fichier, `app/res/values-<langue>/strings.xml`.

## Compiler soi-même

Il vous faut Java 21. Rien d'autre à installer, même pas Android Studio.

```sh
./gradlew apk test
```

L'APK est créé dans `build/apk/`. Il est signé avec une clé temporaire : il ne peut donc pas s'installer par-dessus la version de la page des Releases.

## Licence

[MIT](LICENSE). Assisté par IA (Claude).
