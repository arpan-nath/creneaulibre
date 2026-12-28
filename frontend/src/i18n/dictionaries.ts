const fr = {
  header: {
    home: "CréneauLibre, accueil",
    login: "Espace clinique",
    dashboard: "Tableau de bord",
    language: "Langue",
  },
  footer: {
    label: "Pied de page",
    tagline:
      "Gestion de liste d'attente et alertes de créneaux annulés pour cliniques et salons.",
    links: "Informations légales et contact",
    privacy: "Politique de confidentialité",
    terms: "Conditions d'utilisation",
    copyright: "© 2026 CréneauLibre",
  },
  home: {
    title: "Un rendez-vous annulé trouve preneur tout seul.",
    intro:
      "CréneauLibre propose aussitôt chaque annulation à votre liste d'attente, par SMS ou courriel. La première personne qui répond obtient la place.",
    audience:
      "Pour les cliniques dentaires, de physiothérapie, d'ostéopathie et de chiropratique, ainsi que les salons.",
    register: "Créer mon compte",
    openDashboard: "Ouvrir mon tableau de bord",
    demoHint: "Clinique fictive déjà remplie. Aucune inscription requise.",
    previewTitle: "Exemple de journée",
    previewDay: "Mardi",
    previewBooked: "Réservé",
    previewCancelled: "Annulé à {time}",
    previewFilled: "Comblé",
    previewFilledBy: "Repris par {name} à {time}",
    previewServiceA: "Examen annuel",
    previewServiceB: "Nettoyage dentaire",
    previewServiceC: "Traitement de carie",
    previewServiceD: "Suivi d'orthodontie",
    previewSaved: "Revenu sauvé",
    clinicsTitle: "Moins d'appels pour votre équipe",
    clinicsText:
      "Plus besoin de joindre les gens un par un. Vous annulez le rendez-vous dans CréneauLibre, et la liste d'attente est prévenue.",
    patientsTitle: "Une place plus tôt pour vos clients",
    patientsText:
      "Un clic depuis le SMS ou le courriel suffit, sans compte à créer. Premier arrivé, premier servi, et jamais de double réservation.",
    howTitle: "Comment ça marche",
    step1Title: "Un rendez-vous est annulé",
    step1Text: "Vous libérez le créneau en deux clics dans CréneauLibre.",
    step2Title: "La liste d'attente est prévenue",
    step2Text:
      "Les personnes qui attendent ce service reçoivent un lien personnel par SMS ou courriel.",
    step3Title: "La première qui répond l'obtient",
    step3Text:
      "Le créneau lui est attribué. Les autres voient aussitôt qu'il n'est plus libre.",
    pricingTitle: "Tarifs",
    pricingIntro:
      "Commencez par 14 jours d'essai gratuit, sans carte de crédit. Vous choisissez un forfait ensuite.",
    trialBadge: "14 jours gratuits",
    planSoloFor: "Pour les professionnels qui travaillent seuls.",
    planSolo1: "Annulations offertes automatiquement par SMS et courriel",
    planSolo2: "Page d'inscription publique avec code QR",
    planSolo3: "Suivi des revenus sauvés chaque mois",
    planClinicFor: "Pour les cliniques et les salons avec une équipe.",
    planClinic1: "Horaire de plusieurs praticiens au même endroit",
    planClinic2: "Accès pour l'équipe, sans la facturation",
    planClinic3: "Calendrier partagé avec Google, Apple ou Outlook",
    planCta: "Commencer l'essai gratuit",
  },
  demo: {
    cta: "Essayer la démo (1 clic)",
    loginCta: "Essayer la démo sans compte",
    starting: "Préparation de la démo…",
    errorRateLimited:
      "Trop de démos ont été lancées depuis votre connexion. Patientez une minute, puis réessayez.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorSession:
      "La démo est prête, mais votre session n'a pas pu s'ouvrir. Vérifiez que votre navigateur accepte les témoins (cookies), puis réessayez.",
    errorGeneric:
      "La démo n'a pas pu démarrer. Réessayez dans un instant.",
  },
  auth: {
    title: "Espace clinique",
    intro:
      "Gérez vos annulations et votre liste d'attente au même endroit.",
    trialNote: "14 jours d'essai gratuit, sans carte de crédit.",
    or: "ou",
    loading: "Chargement…",
    modes: "Connexion ou inscription",
    loginTab: "Connexion",
    registerTab: "Inscription",
    clinicName: "Nom de la clinique",
    email: "Courriel",
    password: "Mot de passe",
    passwordHint: "Au moins 8 caractères.",
    loginSubmit: "Se connecter",
    loginLoading: "Connexion en cours…",
    registerSubmit: "Créer le compte",
    registerLoading: "Création du compte…",
    required: "Ce champ est requis.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@clinique.ca.",
    passwordShort: "Le mot de passe doit contenir au moins 8 caractères.",
    errorCredentials: "Courriel ou mot de passe incorrect.",
    errorEmailTaken:
      "Un compte existe déjà avec ce courriel. Connectez-vous plutôt.",
    errorClinicTaken:
      "Une clinique est déjà inscrite sous ce nom. Choisissez un autre nom, par exemple en ajoutant votre quartier ou votre ville.",
    errorConflict:
      "Ces informations sont déjà utilisées par un autre compte. Modifiez le nom de la clinique ou le courriel, ou connectez-vous.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    redirecting: "Ouverture du tableau de bord…",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorSessionOpen:
      "Vos identifiants sont acceptés, mais votre session n'a pas pu s'ouvrir. Vérifiez votre connexion et que votre navigateur accepte les témoins (cookies), puis connectez-vous de nouveau.",
    sessionUnavailable:
      "Impossible de vérifier votre session. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
  claim: {
    loading: "Chargement de votre offre…",
    title: "Une place s’est libérée pour vous",
    until: "Jusqu’à {time}",
    practitioner: "Avec {name}",
    firstCome: "Le premier oui l’obtient",
    expires: "Offre valable jusqu’au",
    countdownLabel: "Temps restant pour répondre",
    submit: "Prendre cette place",
    submitting: "Réservation en cours…",
    ignore:
      "Pas disponible\u00a0? Ignorez cette offre\u00a0: vous gardez votre rang sur la liste d’attente.",
    confirmedTitle: "C’est confirmé",
    addToCalendar: "Ajouter à mon calendrier (.ics)",
    openGoogleCalendar: "Ouvrir dans Google Agenda",
    newTab: "nouvel onglet",
    calendarTitle: "{service} – {clinic}",
    calendarDetails: "Praticien : {practitioner}\nClinique : {clinic}",
    takenTitle: "Quelqu’un a répondu avant vous",
    takenText: "Cette place est déjà prise.",
    expiredTitle: "Cette offre a expiré",
    expiredText: "Le délai pour répondre est écoulé.",
    stillWaitingTitle: "Votre place sur la liste d’attente",
    stillWaitingText:
      "Si votre inscription est toujours active, vous gardez votre rang sur la liste d’attente et nous vous écrirons dès qu’une autre place se libère.",
    nothingToDo: "Vous n’avez rien à faire. Vous pouvez fermer cette page.",
    ineligibleTitle: "Cette offre n’est plus disponible pour vous",
    ineligibleText:
      "Votre inscription sur la liste d’attente a été annulée ou a déjà obtenu un créneau. Ce lien ne permet plus de prendre cette place.",
    ineligibleContact: "Contactez la clinique si vous avez des questions.",
    notFoundTitle: "Offre introuvable",
    notFoundText:
      "Vérifiez que le lien du SMS ou du courriel est complet, puis ouvrez-le de nouveau.",
    errorTitle: "Une erreur est survenue",
    errorLoadText:
      "Impossible d’afficher votre offre. Vérifiez votre connexion et réessayez.",
    errorClaimText:
      "Nous n’avons pas pu confirmer la réservation. Vérifiez votre connexion et réessayez.",
    unconfirmed:
      "Votre tentative précédente n’a pas pu être confirmée. La place est toujours offerte\u00a0: vous pouvez réessayer.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    retry: "Réessayer",
  },
  publicWaitlist: {
    loading: "Chargement de la liste d'attente…",
    title: "Liste d'attente",
    intro:
      "Si un rendez-vous est annulé, vous recevez une alerte rapide avec un lien pour prendre la place. Aucun compte à créer.",
    clinic: "Clinique",
    service: "Service",
    servicePlaceholder: "Choisir un service",
    serviceOption: "{name} ({minutes} min)",
    patientName: "Nom complet",
    channel: "Me prévenir par",
    channelEmail: "Courriel",
    channelSms: "SMS",
    channelBoth: "Courriel et SMS",
    email: "Courriel",
    phone: "Téléphone",
    consent:
      "J'autorise {clinic} à m'envoyer des alertes par SMS ou courriel quand un créneau se libère. Répondez STOP pour vous désinscrire.",
    consentPrivacy: "Consultez notre",
    consentPrivacyLink: "politique de confidentialité",
    newTab: "nouvel onglet",
    submit: "M'inscrire à la liste d'attente",
    submitting: "Inscription en cours…",
    required: "Ce champ est requis.",
    serviceRequired: "Choisissez un service.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@exemple.ca.",
    phoneInvalid:
      "Entrez un numéro valide, par exemple 514 555-0199, ou avec l'indicatif du pays, comme +33 1 23 45 67 89.",
    consentRequired:
      "Cochez cette case pour que la clinique puisse vous prévenir.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorNotFound:
      "Cette clinique ou ce service est introuvable. Rechargez la clinique pour voir les services offerts.",
    errorUncertain:
      "Nous n'avons pas pu confirmer votre inscription. Vérifiez votre connexion et réessayez : si elle est déjà enregistrée, nous vous le dirons.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    reloadClinic: "Recharger la clinique",
    joinedTitle: "Vous êtes sur la liste d'attente",
    joinedTextEmail:
      "Si un créneau se libère, vous recevrez un courriel avec un lien pour le réclamer.",
    joinedTextSms:
      "Si un créneau se libère, vous recevrez un SMS avec un lien pour le réclamer.",
    joinedTextBoth:
      "Si un créneau se libère, vous recevrez un SMS et un courriel avec un lien pour le réclamer.",
    joinedNext:
      "Premier arrivé, premier servi : ouvrez le lien dès que vous le recevez. D'ici là, vous n'avez rien à faire.",
    alreadyTitle: "Vous êtes déjà sur la liste d'attente pour ce service",
    alreadyText:
      "Tout est en ordre : votre inscription est bien enregistrée. La clinique vous préviendra si un créneau se libère.",
    closedTitle: "La liste d'attente n'est pas encore ouverte",
    closedText:
      "{clinic} n'offre aucun service en ligne pour l'instant. Revenez plus tard ou contactez la clinique.",
    notFoundTitle: "Clinique introuvable",
    notFoundText:
      "Vérifiez que le lien est complet, ou demandez à votre clinique de vous l'envoyer de nouveau.",
    loadErrorTitle: "Une erreur est survenue",
    loadErrorText:
      "Impossible d'afficher la liste d'attente. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
  },
  dashboard: {
    loading: "Chargement du tableau de bord…",
    signedInAs: "Compte :",
    logout: "Déconnexion",
    loggingOut: "Déconnexion en cours…",
    refresh: "Actualiser",
    refreshing: "Actualisation…",
    refreshFailed:
      "L'actualisation a échoué. Les listes affichées ne sont peut-être plus à jour.",
    loadFailed:
      "Impossible de charger le tableau de bord. Vérifiez votre connexion et réessayez.",
    retry: "Réessayer",
    slotsTab: "Créneaux",
    waitlistPeople: "Personnes inscrites",
    servicesOffered: "Services offerts",
    service: "Service",
    servicePlaceholder: "Choisir un service",
    serviceFallback: "Service #{id}",
    noServiceHint: "Ajoutez d'abord un service dans la section Services.",
    optional: "facultatif",
    required: "Ce champ est requis.",
    errorSession: "Votre session a expiré. Reconnectez-vous.",
    errorForbidden: "Vous n'avez pas accès à ces données de clinique.",
    errorSubscription:
      "Cette action exige un abonnement actif. Consultez la page Facturation.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    subscriptionPastDue:
      "Votre dernier paiement a échoué. Régularisez-le pour continuer à offrir vos annulations à la liste d'attente.",
    subscriptionCanceled:
      "Votre abonnement est annulé. Réabonnez-vous pour continuer à offrir vos annulations à la liste d'attente.",
    subscriptionTrialOver:
      "Votre essai gratuit est terminé. Choisissez un forfait pour continuer à offrir vos annulations à la liste d'attente.",
    subscriptionRequired:
      "Un abonnement actif est requis pour offrir vos annulations à la liste d'attente.",
    subscriptionLink: "Voir la facturation",
    errorUncertain:
      "Nous n'avons pas pu confirmer l'ajout. Vérifiez votre connexion, puis la liste avant de réessayer, pour éviter un doublon.",
    errorInvalid:
      "Certaines informations ont été refusées. Vérifiez les champs et réessayez.",
    errorConflict:
      "Cet ajout entre en conflit avec des données existantes. Vérifiez la liste et réessayez.",
    errorIneligible:
      "Ce patient ne peut pas être ajouté à la liste d'attente pour ce service.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
    filterLabel: "Filtrer par statut",
    filterAll: "Tous",
    slotBooked: "Réservé",
    slotOpen: "Libre",
    slotClaimed: "Repris",
    slotExpired: "Expiré",
    slotsEmpty: "Aucun créneau pour l'instant.",
    slotsEmptyFilter: "Aucun créneau avec ce statut.",
    cascadeNote:
      "Si les premiers clients ne répondent pas avant l'expiration de l'offre, la vague suivante de la liste d'attente est relancée automatiquement.",
    addSlot: "Ajouter un créneau",
    addingSlot: "Ajout du créneau…",
    slotAdded: "Le créneau est ajouté.",
    practitioner: "Praticien",
    startsAt: "Début",
    endsAt: "Fin",
    timeZoneHint:
      "Heure de Toronto (heure de l'Est), quel que soit le fuseau de votre appareil.",
    timeInvalid: "Entrez une date et une heure valides.",
    timeNonexistent:
      "Cette heure n'existe pas à Toronto : l'horloge avance d'une heure ce jour-là. Choisissez une autre heure.",
    timeAmbiguous:
      "Cette heure survient deux fois à Toronto : l'horloge recule d'une heure ce jour-là. Choisissez une autre heure.",
    endBeforeStart: "La fin doit être après le début.",
    cancelSlot: "Annuler le rendez-vous",
    back: "Retour",
    cancelQuestion:
      "Annuler ce rendez-vous ? Le créneau sera aussitôt offert à la liste d'attente.",
    cancelConfirm: "Confirmer l'annulation",
    cancelling: "Annulation…",
    cancelDone: "Rendez-vous annulé : {details}.",
    offersNone: "Aucune offre envoyée : personne n'attend pour ce service.",
    offersOne: "{count} offre envoyée à la liste d'attente.",
    offersMany: "{count} offres envoyées à la liste d'attente.",
    cancelConflict:
      "Ce rendez-vous ne peut plus être annulé. Vérifiez son statut dans la liste.",
    cancelUncertain:
      "Nous n'avons pas pu confirmer l'annulation. Vérifiez votre connexion, puis le statut du créneau avant de réessayer.",
    offers: "Offres",
    offersLoading: "Chargement des offres…",
    offersEmpty: "Aucune offre pour ce créneau",
    offersFailed:
      "Impossible de charger les offres. Vérifiez votre connexion et réessayez.",
    offersNotFound:
      "Ce créneau est introuvable. Actualisez le tableau de bord.",
    offersRefresh: "Actualiser les offres",
    offerPending: "En attente",
    offerClaimed: "Créneau obtenu",
    offerExpired: "Expirée",
    offerSuperseded: "Créneau déjà pris",
    offerSentAt: "Envoi : {date}",
    offerExpiresAt: "Expiration : {date}",
    copyLink: "Copier le lien",
    copied: "Copié !",
    copyFailed:
      "La copie automatique n'a pas fonctionné. Sélectionnez le lien ci-dessous et copiez-le.",
    offerLink: "Lien de réclamation",
    openLink: "Ouvrir le lien",
    newTab: "nouvel onglet",
    publicLinkTitle: "Votre page d'inscription",
    publicLinkHeading: "Vos clients s'inscrivent eux-mêmes",
    publicLinkText:
      "Affichez ce code QR au comptoir ou partagez le lien : vos clients s'ajoutent à la liste d'attente sans vous appeler.",
    qrAlt: "Code QR menant à la liste d'attente de {clinic}",
    qrUnavailable:
      "Le code QR de votre clinique n'est pas disponible pour l'instant.",
    qrLoading: "Création du code QR…",
    qrFailed:
      "Le code QR n'a pas pu être créé. Le lien ci-dessous fonctionne quand même.",
    downloadSvg: "Télécharger SVG",
    downloadPng: "Télécharger PNG",
    downloadFailed:
      "Le téléchargement n'a pas fonctionné. Réessayez, ou choisissez l'autre format.",
    printPoster: "Imprimer l'affiche comptoir",
    posterTitle: "Un rendez\u2011vous se libère\u00a0?",
    posterText:
      "Scannez ce code pour recevoir une alerte SMS ou courriel dès qu'une place s'ouvre.",
    posterUrl: "Ou rendez-vous à cette adresse :",
    kpiTitle: "Vos résultats",
    kpiLoading: "Chargement des résultats…",
    kpiUnavailable: "Résultats indisponibles pour l'instant.",
    kpiRevenueHint: "Selon le prix de vos services.",
    waitlistEmpty: "Personne n'est en attente pour l'instant.",
    waitlistWaiting: "En attente",
    waitlistNotified: "Prévenu",
    waitlistClaimed: "Créneau obtenu",
    waitlistCancelled: "Annulé",
    removeEntry: "Retirer de la liste",
    removeQuestion:
      "Retirer {name} de la liste d'attente ? Ses offres en cours ne seront plus valables.",
    removeConfirm: "Confirmer le retrait",
    removing: "Retrait en cours…",
    removeDone: "Retrait de la liste d'attente effectué : {name}.",
    removeNotFound:
      "Cette inscription est introuvable. La liste est en cours d'actualisation.",
    removeConflict:
      "Cette inscription a déjà obtenu un créneau ou a déjà été annulée. Vérifiez son statut dans la liste.",
    removeUncertain:
      "Nous n'avons pas pu confirmer le retrait. Vérifiez votre connexion, puis le statut du patient avant de réessayer.",
    addEntry: "Ajouter un patient",
    addingEntry: "Ajout du patient…",
    entryAdded: "Le patient est ajouté à la liste d'attente.",
    patientName: "Nom du patient",
    channel: "Prévenir par",
    channelSummary: "Prévenir par : {channel}",
    channelEmail: "Courriel",
    channelSms: "SMS",
    channelBoth: "Courriel et SMS",
    email: "Courriel",
    phone: "Téléphone",
    emailInvalid: "Entrez un courriel valide, par exemple nom@exemple.ca.",
    phoneInvalid:
      "Entrez un numéro valide, par exemple 514 555-0199, ou avec l'indicatif du pays, comme +33 1 23 45 67 89.",
    servicesEmpty: "Aucun service pour l'instant.",
    addService: "Ajouter un service",
    addingService: "Ajout du service…",
    serviceAdded: "Le service est ajouté.",
    serviceName: "Nom du service",
    duration: "Durée en minutes",
    durationInvalid: "Entrez un nombre entier de minutes supérieur à 0.",
    minutes: "{count} min",
    price: "Prix ($ CA)",
    priceHint: "Sert à calculer vos revenus sauvés. Exemple : 85 ou 85,50.",
    priceInvalid: "Entrez un prix de 0 $ ou plus, par exemple 85 ou 85,50.",
    priceTooHigh: "Entrez un prix de 100 000 $ ou moins.",
    priceNone: "Prix non indiqué",
  },
  nav: {
    label: "Pages de la clinique",
    mobileLabel: "Navigation rapide",
    moreLabel: "Autres pages de la clinique",
    daily: "Au quotidien",
    management: "Gestion",
    schedule: "Horaire",
    waitlist: "Liste d'attente",
    waitlistShort: "Attente",
    waitlistCount: "{count} en attente",
    services: "Services",
    qr: "Code QR",
    more: "Plus",
    close: "Fermer",
    team: "Équipe",
    calendar: "Calendrier",
    billing: "Facturation",
    audit: "Journal d'audit",
    role: "Rôle :",
    roleOwner: "Propriétaire",
    roleStaff: "Équipe",
    refreshFailed:
      "L'actualisation a échoué. Les informations affichées ne sont peut-être plus à jour.",
  },
  team: {
    title: "Équipe",
    loading: "Chargement de l'équipe…",
    loadFailed:
      "Impossible de charger l'équipe. Vérifiez votre connexion et réessayez.",
    ownerOnly:
      "Seul le propriétaire de la clinique peut inviter ou retirer des membres de l'équipe.",
    membersTitle: "Membres actifs",
    you: "Vous",
    memberSince: "Membre depuis : {date}",
    remove: "Retirer",
    removeQuestion:
      "Retirer {email} de l'équipe ? Cette personne n'aura plus accès à la clinique.",
    removeConfirm: "Confirmer le retrait",
    removing: "Retrait en cours…",
    removed: "Retrait de l'équipe effectué : {email}.",
    removeRefused: "Ce compte ne peut pas être retiré de l'équipe.",
    removeNotFound:
      "Ce compte ne fait plus partie de l'équipe. La liste est en cours d'actualisation.",
    removeUncertain:
      "Nous n'avons pas pu confirmer le retrait. Vérifiez votre connexion, puis la liste avant de réessayer.",
    inviteTitle: "Inviter un membre",
    inviteIntro:
      "Cette personne pourra gérer les créneaux, la liste d'attente, les services et le calendrier, mais pas la facturation ni l'équipe.",
    email: "Courriel",
    invite: "Créer l'invitation",
    inviting: "Création de l'invitation…",
    invited:
      "Invitation créée pour {email}. Copiez son lien dans les invitations en attente et envoyez-le à cette personne.",
    required: "Ce champ est requis.",
    emailInvalid: "Entrez un courriel valide, par exemple nom@clinique.ca.",
    errorPending:
      "Une invitation est déjà en attente pour ce courriel. Copiez son lien dans la liste, ou révoquez-la pour en créer une autre.",
    errorEmailTaken:
      "Un compte existe déjà avec ce courriel. Utilisez une autre adresse.",
    errorInvalid: "Ce courriel a été refusé. Vérifiez-le et réessayez.",
    inviteUncertain:
      "Nous n'avons pas pu confirmer l'invitation. Vérifiez votre connexion, puis la liste avant de réessayer.",
    invitationsTitle: "Invitations en attente",
    invitationsEmpty: "Aucune invitation en attente.",
    invitationPending: "En attente",
    invitationExpired: "Expirée",
    expiresAt: "Expiration : {date}",
    copyInvite: "Copier le lien d'invitation",
    inviteLink: "Lien d'invitation",
    revoke: "Révoquer",
    revokeQuestion:
      "Révoquer l'invitation de {email} ? Son lien ne fonctionnera plus.",
    revokeConfirm: "Confirmer la révocation",
    revoking: "Révocation en cours…",
    revoked: "Invitation révoquée : {email}.",
    revokeNotFound:
      "Cette invitation n'est plus en attente. La liste est en cours d'actualisation.",
    revokeUncertain:
      "Nous n'avons pas pu confirmer la révocation. Vérifiez votre connexion, puis la liste avant de réessayer.",
    errorForbidden: "Seul le propriétaire de la clinique peut faire cette action.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
  },
  invite: {
    loading: "Chargement de votre invitation…",
    title: "Rejoignez l'équipe de {clinic}",
    intro: "Choisissez un mot de passe pour créer votre compte.",
    clinic: "Clinique",
    email: "Courriel",
    expires: "Invitation valable jusqu'au",
    password: "Mot de passe",
    passwordHint: "Au moins 8 caractères.",
    confirmPassword: "Confirmer le mot de passe",
    submit: "Créer mon compte",
    submitting: "Création du compte…",
    opening: "Votre compte est créé. Ouverture du tableau de bord…",
    required: "Ce champ est requis.",
    passwordShort: "Le mot de passe doit contenir au moins 8 caractères.",
    passwordMismatch: "Les deux mots de passe ne sont pas identiques.",
    login: "Se connecter",
    retry: "Réessayer",
    notFoundTitle: "Invitation introuvable",
    notFoundText:
      "Vérifiez que le lien est complet, ou demandez à la clinique de vous l'envoyer de nouveau.",
    expiredTitle: "Cette invitation a expiré",
    expiredText:
      "Demandez au propriétaire de la clinique de vous envoyer une nouvelle invitation.",
    revokedTitle: "Cette invitation a été révoquée",
    revokedText:
      "Ce lien ne permet plus de rejoindre l'équipe. Contactez le propriétaire de la clinique si vous avez des questions.",
    usedTitle: "Cette invitation n'est plus disponible",
    usedText:
      "Elle a déjà été utilisée. Si vous avez créé votre compte, connectez-vous avec votre courriel et votre mot de passe.",
    errorTitle: "Une erreur est survenue",
    errorLoad:
      "Impossible d'afficher votre invitation. Vérifiez votre connexion et réessayez.",
    sessionTitle: "Votre compte est créé",
    sessionText:
      "Votre session n'a toutefois pas pu s'ouvrir. Vérifiez votre connexion et que votre navigateur accepte les témoins (cookies), puis réessayez ou connectez-vous.",
    errorEmailTaken:
      "Un compte existe déjà avec ce courriel. Connectez-vous, ou demandez à la clinique d'inviter une autre adresse.",
    errorInvalid:
      "Ce mot de passe a été refusé. Choisissez-en un autre d'au moins 8 caractères.",
    errorUncertain:
      "Nous n'avons pas pu confirmer la création de votre compte. Vérifiez votre connexion et réessayez : si le compte existe déjà, nous vous le dirons.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
  },
  calendar: {
    title: "Calendrier",
    loading: "Chargement du calendrier…",
    loadFailed:
      "Impossible de charger le calendrier. Vérifiez votre connexion et réessayez.",
    feedTitle: "S'abonner au calendrier",
    feedText:
      "Ajoutez ce lien à votre application de calendrier pour y voir les créneaux de la clinique. Ils s'y mettent à jour automatiquement.",
    feedPrivate:
      "Ce lien est privé : toute personne qui l'a peut voir les créneaux de la clinique.",
    feedUrl: "Lien privé du calendrier",
    timezone: "Fuseau horaire de la clinique",
    setupTitle: "Comment l'ajouter",
    google: "Google Agenda",
    googleSteps:
      "Sur un ordinateur, ouvrez Google Agenda.\nÀ côté de « Autres agendas », cliquez sur +, puis sur « À partir de l'URL ».\nCollez le lien, puis cliquez sur « Ajouter un agenda ».",
    googleNote:
      "Google peut mettre plusieurs heures à afficher les changements.",
    apple: "Calendrier Apple",
    appleSteps:
      "Sur Mac, ouvrez Calendrier, puis Fichier > Nouvel abonnement à un calendrier.\nSur iPhone ou iPad, ouvrez Calendrier, touchez Calendriers, puis ajoutez un calendrier avec abonnement.\nCollez le lien et confirmez l'abonnement.",
    outlook: "Outlook",
    outlookSteps:
      "Ouvrez le calendrier d'Outlook sur le Web.\nChoisissez « Ajouter un calendrier », puis « S'abonner à partir du web ».\nCollez le lien, donnez un nom au calendrier, puis importez-le.",
    outlookNote:
      "Outlook peut mettre plusieurs heures à afficher les changements.",
    rotate: "Régénérer le lien",
    rotateQuestion:
      "Régénérer le lien ? Le lien actuel cessera aussitôt de fonctionner, et chaque calendrier abonné devra être ajouté de nouveau.",
    rotateConfirm: "Confirmer la régénération",
    rotating: "Régénération en cours…",
    rotated:
      "Le lien est régénéré. L'ancien ne fonctionne plus : utilisez celui affiché ci-dessus.",
    rotateOwnerOnly:
      "Seul le propriétaire de la clinique peut régénérer ce lien privé.",
    rotateUncertain:
      "Nous n'avons pas pu confirmer la régénération. Vérifiez votre connexion, actualisez la page, puis copiez de nouveau le lien.",
    importTitle: "Importer un fichier .ics",
    importText:
      "Ajoutez comme créneaux réservés les rendez-vous à venir exportés d'un autre calendrier. Les doublons et les rendez-vous passés sont ignorés.",
    noServices:
      "Il faut au moins un service pour importer des rendez-vous. Créez-en un dans la section Services du tableau de bord.",
    noServicesLink: "Aller aux services",
    practitioner: "Praticien par défaut (facultatif)",
    practitionerHint:
      "Vous pouvez laisser ce champ vide si chaque événement a un titre.",
    source: "Rendez-vous à importer",
    chooseFile: "Choisir un fichier .ics",
    changeFile: "Choisir un autre fichier",
    fileHint: "256 Ko au maximum.",
    readingFile: "Lecture du fichier…",
    fileSelected: "Fichier choisi : {name}",
    clearFile: "Retirer le fichier",
    paste: "Ou collez le contenu du fichier .ics",
    required: "Ce champ est requis.",
    contentRequired:
      "Choisissez un fichier .ics ou collez son contenu ci-dessous.",
    contentTooLarge:
      "Ce contenu dépasse 256 Ko. Exportez une période plus courte et réessayez.",
    contentInvalid:
      "Ce contenu n'est pas un calendrier .ics. Il doit contenir BEGIN:VCALENDAR.",
    fileUnreadable: "Impossible de lire ce fichier. Choisissez-le de nouveau.",
    submit: "Importer les rendez-vous",
    submitting: "Importation en cours…",
    resultTitle: "Importation terminée",
    resultNone: "Aucun nouveau créneau n'a été ajouté.",
    resultSome: "Les nouveaux créneaux sont dans le tableau de bord.",
    imported: "Importés",
    skippedDuplicates: "Doublons ignorés",
    skippedPast: "Passés ignorés",
    viewSlots: "Voir les créneaux",
    errorInvalid:
      "L'importation a été refusée. Vérifiez que le contenu est un calendrier .ics valide de 256 Ko au maximum. Si des événements n'ont pas de titre, indiquez un praticien.",
    errorNotFound:
      "Ce service est introuvable. Choisissez-en un autre dans la liste actualisée.",
    errorUncertain:
      "Nous n'avons pas pu confirmer l'importation. Vérifiez votre connexion et réessayez : les créneaux déjà importés seront ignorés.",
    errorForbidden: "Vous n'avez pas accès au calendrier de cette clinique.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
  },
  billing: {
    title: "Facturation",
    loading: "Chargement de la facturation…",
    refresh: "Actualiser",
    refreshing: "Actualisation…",
    retry: "Réessayer",
    loadFailed:
      "Impossible de charger la facturation. Vérifiez votre connexion et réessayez.",
    refreshFailed:
      "L'actualisation a échoué. Les informations affichées ne sont peut-être plus à jour.",
    checkoutSuccess:
      "Merci ! Votre abonnement sera à jour d'ici quelques instants. Si le statut ci-dessous n'a pas changé, actualisez la page.",
    checkoutCancel:
      "Le paiement n'a pas été complété. Vous pouvez choisir un forfait quand vous le voulez.",
    notConfigured:
      "Stripe n'est pas encore configuré dans cet environnement : le paiement en ligne est indisponible pour le moment. Vos données et votre tableau de bord restent accessibles.",
    ownerOnly:
      "Seul le propriétaire de la clinique peut gérer l'abonnement et la facturation. Vous consultez cette page en lecture seule.",
    statusTitle: "Votre abonnement",
    statusTrialing: "Essai gratuit",
    statusTrialOver: "Essai terminé",
    statusActive: "Actif",
    statusPastDue: "Paiement en retard",
    statusCanceled: "Annulé",
    trialDaysOne: "Il reste {count} jour à votre essai gratuit.",
    trialDaysMany: "Il reste {count} jours à votre essai gratuit.",
    trialOverText:
      "Il reste 0 jour à votre essai gratuit. Choisissez un forfait pour continuer à offrir vos annulations à la liste d'attente.",
    activeText: "Votre abonnement est en règle.",
    pastDueText:
      "Votre dernier paiement a échoué. Mettez à jour votre mode de paiement pour continuer à offrir vos annulations à la liste d'attente.",
    canceledText:
      "Votre abonnement est annulé. Choisissez un forfait pour vous réabonner.",
    currentPlan: "Forfait",
    trialEnd: "Fin de l'essai",
    periodEnd: "Fin de la période en cours",
    planTrial: "Essai",
    planSolo: "Solo",
    planClinic: "Clinique",
    manage: "Gérer mon abonnement",
    roiTitle: "Ce que CréneauLibre vous rapporte",
    filledSlots: "Créneaux comblés ce mois-ci",
    savedRevenue: "Revenus sauvés ce mois-ci",
    activeWaitlist: "Clients en liste d'attente",
    plansTitle: "Forfaits",
    priceSolo: "29 $ CA / mois",
    priceClinic: "49 $ CA / mois",
    current: "Forfait actuel",
    subscribe: "S'abonner",
    managePlan: "Gérer dans le portail",
    upgrade: "Passer à ce forfait",
    downgrade: "Passer à ce forfait",
    redirecting: "Ouverture de Stripe…",
    errorForbidden: "Vous n'avez pas accès à la facturation de cette clinique.",
    errorRateLimited: "Trop de tentatives. Veuillez réessayer dans un instant.",
    errorNetwork:
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
    errorNoCustomer:
      "Aucun compte de facturation n'existe encore pour cette clinique. Choisissez d'abord un forfait.",
    errorAlreadySubscribed:
      "Un abonnement est déjà en cours pour cette clinique. Utilisez « Gérer mon abonnement » pour changer de forfait ou mettre à jour votre paiement dans le portail de facturation.",
    errorGeneric: "Une erreur est survenue. Réessayez dans un instant.",
  },
  audit: {
    title: "Journal d'audit",
    intro:
      "Retrouvez qui a fait quoi dans votre clinique. Les heures sont celles de Toronto.",
    loading: "Chargement du journal d'audit…",
    loadFailed:
      "Impossible de charger le journal d'audit. Vérifiez votre connexion et réessayez.",
    restrictedTitle: "Accès réservé au propriétaire",
    restrictedText:
      "Le journal d'audit est réservé au propriétaire de la clinique. Si vous avez besoin d'un renseignement, adressez-vous à cette personne.",
    backToDashboard: "Retour au tableau de bord",
    filtersTitle: "Filtres",
    filterAction: "Action",
    allActions: "Toutes les actions",
    filterEntity: "Type d'élément",
    allEntities: "Tous les types",
    from: "Du",
    to: "Au",
    rangeInvalid: "Choisissez une date égale ou postérieure à la date de début.",
    resetFilters: "Réinitialiser les filtres",
    eventsTitle: "Événements",
    empty:
      "Aucun événement pour l'instant. Les prochaines actions de votre équipe apparaîtront ici.",
    emptyFiltered: "Aucun événement ne correspond à ces filtres.",
    columnDate: "Date et heure",
    columnActor: "Auteur",
    columnAction: "Action",
    columnEntity: "Élément",
    columnDetails: "Détails",
    system: "Système",
    pagination: "Pagination du journal d'audit",
    totalOne: "{count} événement",
    totalMany: "{count} événements",
    pageOf: "Page {page} / {total}",
    previous: "Précédent",
    next: "Suivant",
    actions: {
      SLOT_CREATED: "Créneau créé",
      SLOT_UPDATED: "Créneau modifié",
      SLOT_DELETED: "Créneau supprimé",
      SLOT_CANCELLED: "Créneau annulé",
      STAFF_INVITED: "Membre invité",
      STAFF_INVITATION_REVOKED: "Invitation révoquée",
      STAFF_INVITATION_ACCEPTED: "Invitation acceptée",
      STAFF_REMOVED: "Membre retiré",
      SERVICE_CREATED: "Service créé",
      SERVICE_UPDATED: "Service modifié",
      SERVICE_PRICE_CHANGED: "Prix modifié",
      SERVICE_DELETED: "Service supprimé",
      WAITLIST_ENTRY_DELETED: "Inscription supprimée",
    },
    entities: {
      SLOT: "Créneau",
      SERVICE: "Service",
      STAFF_INVITATION: "Invitation",
      USER: "Compte utilisateur",
      WAITLIST_ENTRY: "Inscription à la liste d'attente",
    },
    statuses: {
      BOOKED: "Réservé",
      OPEN: "Libre",
      CLAIMED: "Repris",
      EXPIRED: "Expiré",
      WAITING: "En attente",
      NOTIFIED: "Prévenu",
      CANCELLED: "Annulé",
      PENDING: "En attente",
      ACCEPTED: "Acceptée",
      REVOKED: "Révoquée",
    },
    /** Statuses that read differently for a waitlist entry. */
    waitlistStatuses: {
      CLAIMED: "Créneau obtenu",
    },
    sources: {
      ICS_IMPORT: "Import .ics",
    },
    priceChange: "{service}\u00a0: {change}",
    minutes: "{count} min",
    offersOne: "{count} offre envoyée",
    offersMany: "{count} offres envoyées",
    serviceNumber: "Service n°\u00a0{id}",
  },
};

export type Dictionary = typeof fr;

const en: Dictionary = {
  header: {
    home: "CréneauLibre, home",
    login: "Clinic sign-in",
    dashboard: "Dashboard",
    language: "Language",
  },
  footer: {
    label: "Footer",
    tagline:
      "Waitlist management and cancelled-slot alerts for clinics and salons.",
    links: "Legal information and contact",
    privacy: "Privacy Policy",
    terms: "Terms of Service",
    copyright: "© 2026 CréneauLibre",
  },
  home: {
    title: "Cancelled appointments that fill themselves.",
    intro:
      "CréneauLibre offers every cancellation to your waitlist right away, by text or email. The first person to respond gets the spot.",
    audience:
      "For dental, physiotherapy, osteopathy and chiropractic clinics, and for salons.",
    register: "Create my account",
    openDashboard: "Open my dashboard",
    demoHint: "A fictional clinic, already filled in. No sign-up required.",
    previewTitle: "Example of a day",
    previewDay: "Tuesday",
    previewBooked: "Booked",
    previewCancelled: "Cancelled at {time}",
    previewFilled: "Filled",
    previewFilledBy: "Taken by {name} at {time}",
    previewServiceA: "Annual exam",
    previewServiceB: "Dental cleaning",
    previewServiceC: "Cavity treatment",
    previewServiceD: "Orthodontic follow-up",
    previewSaved: "Revenue saved",
    clinicsTitle: "Fewer calls for your team",
    clinicsText:
      "No more reaching people one by one. You cancel the appointment in CréneauLibre, and the waitlist is notified.",
    patientsTitle: "An earlier spot for your clients",
    patientsText:
      "One click from the text or email is enough, with no account to create. First come, first served, and never a double booking.",
    howTitle: "How it works",
    step1Title: "An appointment is cancelled",
    step1Text: "You release the slot in two clicks in CréneauLibre.",
    step2Title: "The waitlist is notified",
    step2Text:
      "People waiting for that service receive a personal link by text or email.",
    step3Title: "The first to respond gets it",
    step3Text:
      "The slot is theirs. Everyone else sees right away that it is no longer available.",
    pricingTitle: "Pricing",
    pricingIntro:
      "Start with a 14-day free trial, no credit card needed. You choose a plan afterwards.",
    trialBadge: "14 days free",
    planSoloFor: "For professionals who work on their own.",
    planSolo1: "Cancellations offered automatically by text and email",
    planSolo2: "Public sign-up page with a QR code",
    planSolo3: "Saved revenue tracked every month",
    planClinicFor: "For clinics and salons with a team.",
    planClinic1: "Schedules of several practitioners in one place",
    planClinic2: "Access for your team, without billing",
    planClinic3: "Calendar shared with Google, Apple or Outlook",
    planCta: "Start the free trial",
  },
  demo: {
    cta: "Try the 1-click demo",
    loginCta: "Try the demo without an account",
    starting: "Preparing the demo…",
    errorRateLimited:
      "Too many demos were started from your connection. Wait a minute, then try again.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorSession:
      "The demo is ready, but your session could not be opened. Check that your browser accepts cookies, then try again.",
    errorGeneric: "The demo could not be started. Try again in a moment.",
  },
  auth: {
    title: "Clinic sign-in",
    intro: "Manage your cancellations and your waitlist in one place.",
    trialNote: "14-day free trial, no credit card needed.",
    or: "or",
    loading: "Loading…",
    modes: "Sign in or sign up",
    loginTab: "Sign in",
    registerTab: "Sign up",
    clinicName: "Clinic name",
    email: "Email",
    password: "Password",
    passwordHint: "At least 8 characters.",
    loginSubmit: "Sign in",
    loginLoading: "Signing in…",
    registerSubmit: "Create account",
    registerLoading: "Creating account…",
    required: "This field is required.",
    emailInvalid: "Enter a valid email, for example name@clinic.ca.",
    passwordShort: "The password must be at least 8 characters long.",
    errorCredentials: "Incorrect email or password.",
    errorEmailTaken:
      "An account already exists with this email. Sign in instead.",
    errorClinicTaken:
      "A clinic is already registered under this name. Choose another name, for example by adding your neighbourhood or city.",
    errorConflict:
      "This information is already used by another account. Change the clinic name or the email, or sign in.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    redirecting: "Opening the dashboard…",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorSessionOpen:
      "Your credentials were accepted, but your session could not be opened. Check your connection and that your browser accepts cookies, then sign in again.",
    sessionUnavailable:
      "We could not check your session. Check your connection and try again.",
    retry: "Try again",
  },
  claim: {
    loading: "Loading your offer…",
    title: "A slot has opened up for you",
    until: "Until {time}",
    practitioner: "With {name}",
    firstCome: "The first yes gets it",
    expires: "Offer valid until",
    countdownLabel: "Time left to respond",
    submit: "Claim this slot",
    submitting: "Booking…",
    ignore:
      "Not available? Ignore this offer — you keep your spot on the waitlist.",
    confirmedTitle: "You’re confirmed",
    addToCalendar: "Add to my calendar (.ics)",
    openGoogleCalendar: "Open in Google Calendar",
    newTab: "new tab",
    calendarTitle: "{service} – {clinic}",
    calendarDetails: "Practitioner: {practitioner}\nClinic: {clinic}",
    takenTitle: "Someone else answered first",
    takenText: "This slot has already been taken.",
    expiredTitle: "This offer has expired",
    expiredText: "The time to respond has run out.",
    stillWaitingTitle: "Your spot on the waitlist",
    stillWaitingText:
      "If your waitlist registration is still active, you keep your place on the waitlist and we’ll message you as soon as another slot opens.",
    nothingToDo: "There is nothing you need to do. You can close this page.",
    ineligibleTitle: "This offer is no longer available to you",
    ineligibleText:
      "Your waitlist registration was cancelled or has already been used to get a slot. This link can no longer be used to claim this slot.",
    ineligibleContact: "Contact the clinic if you have any questions.",
    notFoundTitle: "Offer not found",
    notFoundText:
      "Check that the link from the text or email is complete, then open it again.",
    errorTitle: "Something went wrong",
    errorLoadText:
      "We could not display your offer. Check your connection and try again.",
    errorClaimText:
      "We could not confirm the booking. Check your connection and try again.",
    unconfirmed:
      "Your previous attempt could not be confirmed. The slot is still being offered, so you can try again.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    retry: "Try again",
  },
  publicWaitlist: {
    loading: "Loading the waitlist…",
    title: "Waitlist",
    intro:
      "If an appointment is cancelled, you get a quick alert with a link to take the spot. No account to create.",
    clinic: "Clinic",
    service: "Service",
    servicePlaceholder: "Choose a service",
    serviceOption: "{name} ({minutes} min)",
    patientName: "Full name",
    channel: "Notify me by",
    channelEmail: "Email",
    channelSms: "Text message",
    channelBoth: "Email and text message",
    email: "Email",
    phone: "Phone",
    consent:
      "I authorize {clinic} to send me alerts by text message or email when a slot opens up. Reply STOP to unsubscribe.",
    consentPrivacy: "See our",
    consentPrivacyLink: "privacy policy",
    newTab: "new tab",
    submit: "Join the waitlist",
    submitting: "Joining…",
    required: "This field is required.",
    serviceRequired: "Choose a service.",
    emailInvalid: "Enter a valid email, for example name@example.com.",
    phoneInvalid:
      "Enter a valid number, for example 514-555-0199, or include the country code, such as +33 1 23 45 67 89.",
    consentRequired: "Check this box so the clinic can notify you.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorNotFound:
      "This clinic or service could not be found. Reload the clinic to see the services it offers.",
    errorUncertain:
      "We could not confirm that you joined. Check your connection and try again: if you are already on the list, we will let you know.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    reloadClinic: "Reload the clinic",
    joinedTitle: "You are on the waitlist",
    joinedTextEmail:
      "If a slot opens up, you will receive an email with a link to claim it.",
    joinedTextSms:
      "If a slot opens up, you will receive a text message with a link to claim it.",
    joinedTextBoth:
      "If a slot opens up, you will receive a text message and an email with a link to claim it.",
    joinedNext:
      "First come, first served: open the link as soon as you get it. Until then, there is nothing you need to do.",
    alreadyTitle: "You are already on the waitlist for this service",
    alreadyText:
      "Everything is in order: your registration is on file. You will be notified if a slot opens up.",
    closedTitle: "The waitlist is not open yet",
    closedText:
      "{clinic} has no services available online right now. Check back later or contact the clinic.",
    notFoundTitle: "Clinic not found",
    notFoundText:
      "Check that the link is complete, or ask your clinic to send it to you again.",
    loadErrorTitle: "Something went wrong",
    loadErrorText:
      "We could not display the waitlist. Check your connection and try again.",
    retry: "Try again",
  },
  dashboard: {
    loading: "Loading the dashboard…",
    signedInAs: "Account:",
    logout: "Sign out",
    loggingOut: "Signing out…",
    refresh: "Refresh",
    refreshing: "Refreshing…",
    refreshFailed: "Refresh failed. The lists shown may be out of date.",
    loadFailed:
      "Could not load the dashboard. Check your connection and try again.",
    retry: "Try again",
    slotsTab: "Slots",
    waitlistPeople: "People on the list",
    servicesOffered: "Services offered",
    service: "Service",
    servicePlaceholder: "Choose a service",
    serviceFallback: "Service #{id}",
    noServiceHint: "Add a service in the Services section first.",
    optional: "optional",
    required: "This field is required.",
    errorSession: "Your session has expired. Sign in again.",
    errorForbidden: "You don't have access to this clinic's data.",
    errorSubscription:
      "This action requires an active subscription. See the Billing page.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    subscriptionPastDue:
      "Your last payment failed. Update your payment to keep offering cancellations to your waitlist.",
    subscriptionCanceled:
      "Your subscription is canceled. Subscribe again to keep offering cancellations to your waitlist.",
    subscriptionTrialOver:
      "Your free trial has ended. Choose a plan to keep offering cancellations to your waitlist.",
    subscriptionRequired:
      "An active subscription is required to offer cancellations to your waitlist.",
    subscriptionLink: "Go to billing",
    errorUncertain:
      "We could not confirm that this was added. Check your connection, then check the list before trying again, to avoid a duplicate.",
    errorInvalid:
      "Some of the information was rejected. Check the fields and try again.",
    errorConflict:
      "This conflicts with existing data. Check the list and try again.",
    errorIneligible:
      "This patient cannot be added to the waitlist for this service.",
    errorGeneric: "Something went wrong. Try again in a moment.",
    filterLabel: "Filter by status",
    filterAll: "All",
    slotBooked: "Booked",
    slotOpen: "Open",
    slotClaimed: "Claimed",
    slotExpired: "Expired",
    slotsEmpty: "No slots yet.",
    slotsEmptyFilter: "No slots with this status.",
    cascadeNote:
      "If the first clients don't reply before the offer expires, the next wave on the waitlist is notified automatically.",
    addSlot: "Add a slot",
    addingSlot: "Adding slot…",
    slotAdded: "The slot has been added.",
    practitioner: "Practitioner",
    startsAt: "Start",
    endsAt: "End",
    timeZoneHint:
      "Toronto time (Eastern Time), whatever time zone your device uses.",
    timeInvalid: "Enter a valid date and time.",
    timeNonexistent:
      "This time does not exist in Toronto: clocks go forward one hour that day. Choose another time.",
    timeAmbiguous:
      "This time occurs twice in Toronto: clocks go back one hour that day. Choose another time.",
    endBeforeStart: "The end must be after the start.",
    cancelSlot: "Cancel appointment",
    back: "Go back",
    cancelQuestion:
      "Cancel this appointment? The slot will be offered to the waitlist right away.",
    cancelConfirm: "Confirm cancellation",
    cancelling: "Cancelling…",
    cancelDone: "Appointment cancelled: {details}.",
    offersNone: "No offers sent: nobody is waiting for this service.",
    offersOne: "{count} offer sent to the waitlist.",
    offersMany: "{count} offers sent to the waitlist.",
    cancelConflict:
      "This appointment can no longer be cancelled. Check its status in the list.",
    cancelUncertain:
      "We could not confirm the cancellation. Check your connection, then check the slot's status before trying again.",
    offers: "Offers",
    offersLoading: "Loading offers…",
    offersEmpty: "No offers for this slot",
    offersFailed:
      "Could not load the offers. Check your connection and try again.",
    offersNotFound: "This slot could not be found. Refresh the dashboard.",
    offersRefresh: "Refresh offers",
    offerPending: "Pending",
    offerClaimed: "Got the slot",
    offerExpired: "Expired",
    offerSuperseded: "Slot already taken",
    offerSentAt: "Sent: {date}",
    offerExpiresAt: "Expires: {date}",
    copyLink: "Copy link",
    copied: "Copied!",
    copyFailed:
      "Automatic copying did not work. Select the link below and copy it.",
    offerLink: "Claim link",
    openLink: "Open link",
    newTab: "new tab",
    publicLinkTitle: "Your sign-up page",
    publicLinkHeading: "Your clients sign themselves up",
    publicLinkText:
      "Display this QR code at the counter or share the link: your clients join the waitlist without calling you.",
    qrAlt: "QR code leading to the {clinic} waitlist",
    qrUnavailable: "Your clinic's QR code is not available right now.",
    qrLoading: "Creating the QR code…",
    qrFailed:
      "The QR code could not be created. The link below still works.",
    downloadSvg: "Download SVG",
    downloadPng: "Download PNG",
    downloadFailed:
      "The download did not work. Try again, or choose the other format.",
    printPoster: "Print the counter poster",
    posterTitle: "Looking for an earlier appointment?",
    posterText:
      "Scan this code to get a text or email alert as soon as a spot opens up.",
    posterUrl: "Or go to this address:",
    kpiTitle: "Your results",
    kpiLoading: "Loading results…",
    kpiUnavailable: "Results are unavailable right now.",
    kpiRevenueHint: "Based on the price of your services.",
    waitlistEmpty: "Nobody is waiting right now.",
    waitlistWaiting: "Waiting",
    waitlistNotified: "Notified",
    waitlistClaimed: "Got a slot",
    waitlistCancelled: "Cancelled",
    removeEntry: "Remove from waitlist",
    removeQuestion:
      "Remove {name} from the waitlist? Their pending offers will no longer be valid.",
    removeConfirm: "Confirm removal",
    removing: "Removing…",
    removeDone: "Removed from the waitlist: {name}.",
    removeNotFound:
      "This waitlist entry could not be found. The list is being refreshed.",
    removeConflict:
      "This patient already got a slot or was already removed. Check their status in the list.",
    removeUncertain:
      "We could not confirm the removal. Check your connection, then check the patient's status before trying again.",
    addEntry: "Add a patient",
    addingEntry: "Adding patient…",
    entryAdded: "The patient has been added to the waitlist.",
    patientName: "Patient name",
    channel: "Notify by",
    channelSummary: "Notify by: {channel}",
    channelEmail: "Email",
    channelSms: "Text message",
    channelBoth: "Email and text message",
    email: "Email",
    phone: "Phone",
    emailInvalid: "Enter a valid email, for example name@example.com.",
    phoneInvalid:
      "Enter a valid number, for example 514-555-0199, or include the country code, such as +33 1 23 45 67 89.",
    servicesEmpty: "No services yet.",
    addService: "Add a service",
    addingService: "Adding service…",
    serviceAdded: "The service has been added.",
    serviceName: "Service name",
    duration: "Duration in minutes",
    durationInvalid: "Enter a whole number of minutes greater than 0.",
    minutes: "{count} min",
    price: "Price ($ CAD)",
    priceHint: "Used to calculate your saved revenue. Example: 85 or 85.50.",
    priceInvalid: "Enter a price of $0 or more, for example 85 or 85.50.",
    priceTooHigh: "Enter a price of $100,000 or less.",
    priceNone: "No price set",
  },
  nav: {
    label: "Clinic pages",
    mobileLabel: "Quick navigation",
    moreLabel: "Other clinic pages",
    daily: "Daily",
    management: "Management",
    schedule: "Schedule",
    waitlist: "Waitlist",
    waitlistShort: "Waitlist",
    waitlistCount: "{count} waiting",
    services: "Services",
    qr: "QR Code",
    more: "More",
    close: "Close",
    team: "Team",
    calendar: "Calendar",
    billing: "Billing",
    audit: "Audit log",
    role: "Role:",
    roleOwner: "Owner",
    roleStaff: "Staff",
    refreshFailed: "Refresh failed. The information shown may be out of date.",
  },
  team: {
    title: "Team",
    loading: "Loading the team…",
    loadFailed: "Could not load the team. Check your connection and try again.",
    ownerOnly: "Only the clinic owner can invite or remove team members.",
    membersTitle: "Active members",
    you: "You",
    memberSince: "Member since: {date}",
    remove: "Remove",
    removeQuestion:
      "Remove {email} from the team? They will no longer have access to the clinic.",
    removeConfirm: "Confirm removal",
    removing: "Removing…",
    removed: "Removed from the team: {email}.",
    removeRefused: "This account cannot be removed from the team.",
    removeNotFound:
      "This account is no longer on the team. The list is being refreshed.",
    removeUncertain:
      "We could not confirm the removal. Check your connection, then check the list before trying again.",
    inviteTitle: "Invite a member",
    inviteIntro:
      "They will be able to manage slots, the waitlist, services and the calendar, but not billing or the team.",
    email: "Email",
    invite: "Create invitation",
    inviting: "Creating invitation…",
    invited:
      "Invitation created for {email}. Copy its link from the pending invitations and send it to them.",
    required: "This field is required.",
    emailInvalid: "Enter a valid email, for example name@clinic.ca.",
    errorPending:
      "An invitation is already pending for this email. Copy its link from the list, or revoke it to create another one.",
    errorEmailTaken:
      "An account already exists with this email. Use another address.",
    errorInvalid: "This email was rejected. Check it and try again.",
    inviteUncertain:
      "We could not confirm the invitation. Check your connection, then check the list before trying again.",
    invitationsTitle: "Pending invitations",
    invitationsEmpty: "No pending invitations.",
    invitationPending: "Pending",
    invitationExpired: "Expired",
    expiresAt: "Expires: {date}",
    copyInvite: "Copy invite link",
    inviteLink: "Invite link",
    revoke: "Revoke",
    revokeQuestion:
      "Revoke the invitation for {email}? Its link will stop working.",
    revokeConfirm: "Confirm revocation",
    revoking: "Revoking…",
    revoked: "Invitation revoked: {email}.",
    revokeNotFound:
      "This invitation is no longer pending. The list is being refreshed.",
    revokeUncertain:
      "We could not confirm the revocation. Check your connection, then check the list before trying again.",
    errorForbidden: "Only the clinic owner can do this.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
  },
  invite: {
    loading: "Loading your invitation…",
    title: "Join the {clinic} team",
    intro: "Choose a password to create your account.",
    clinic: "Clinic",
    email: "Email",
    expires: "Invitation valid until",
    password: "Password",
    passwordHint: "At least 8 characters.",
    confirmPassword: "Confirm password",
    submit: "Create my account",
    submitting: "Creating account…",
    opening: "Your account has been created. Opening the dashboard…",
    required: "This field is required.",
    passwordShort: "The password must be at least 8 characters long.",
    passwordMismatch: "The two passwords do not match.",
    login: "Sign in",
    retry: "Try again",
    notFoundTitle: "Invitation not found",
    notFoundText:
      "Check that the link is complete, or ask the clinic to send it to you again.",
    expiredTitle: "This invitation has expired",
    expiredText: "Ask the clinic owner to send you a new invitation.",
    revokedTitle: "This invitation has been revoked",
    revokedText:
      "This link can no longer be used to join the team. Contact the clinic owner if you have any questions.",
    usedTitle: "This invitation is no longer available",
    usedText:
      "It has already been used. If you created your account, sign in with your email and password.",
    errorTitle: "Something went wrong",
    errorLoad:
      "We could not display your invitation. Check your connection and try again.",
    sessionTitle: "Your account has been created",
    sessionText:
      "However, your session could not be opened. Check your connection and that your browser accepts cookies, then try again or sign in.",
    errorEmailTaken:
      "An account already exists with this email. Sign in, or ask the clinic to invite another address.",
    errorInvalid:
      "This password was rejected. Choose another one with at least 8 characters.",
    errorUncertain:
      "We could not confirm that your account was created. Check your connection and try again: if the account already exists, we will let you know.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
  },
  calendar: {
    title: "Calendar",
    loading: "Loading the calendar…",
    loadFailed:
      "Could not load the calendar. Check your connection and try again.",
    feedTitle: "Subscribe to the calendar",
    feedText:
      "Add this link to your calendar app to see the clinic's slots there. They update automatically.",
    feedPrivate:
      "This link is private: anyone who has it can see the clinic's slots.",
    feedUrl: "Private calendar link",
    timezone: "Clinic time zone",
    setupTitle: "How to add it",
    google: "Google Calendar",
    googleSteps:
      "On a computer, open Google Calendar.\nNext to “Other calendars”, click +, then “From URL”.\nPaste the link, then click “Add calendar”.",
    googleNote: "Google can take several hours to show changes.",
    apple: "Apple Calendar",
    appleSteps:
      "On a Mac, open Calendar, then File > New Calendar Subscription.\nOn an iPhone or iPad, open Calendar, tap Calendars, then add a subscription calendar.\nPaste the link and confirm the subscription.",
    outlook: "Outlook",
    outlookSteps:
      "Open the calendar in Outlook on the web.\nChoose “Add calendar”, then “Subscribe from web”.\nPaste the link, name the calendar, then import it.",
    outlookNote: "Outlook can take several hours to show changes.",
    rotate: "Regenerate link",
    rotateQuestion:
      "Regenerate the link? The current link will stop working immediately, and every subscribed calendar will have to be added again.",
    rotateConfirm: "Confirm regeneration",
    rotating: "Regenerating…",
    rotated:
      "The link has been regenerated. The old one no longer works: use the one shown above.",
    rotateOwnerOnly: "Only the clinic owner can regenerate this private link.",
    rotateUncertain:
      "We could not confirm the regeneration. Check your connection, refresh the page, then copy the link again.",
    importTitle: "Import an .ics file",
    importText:
      "Add upcoming appointments exported from another calendar as booked slots. Duplicates and past appointments are skipped.",
    noServices:
      "You need at least one service to import appointments. Create one in the Services section of the dashboard.",
    noServicesLink: "Go to services",
    practitioner: "Default practitioner (optional)",
    practitionerHint: "You can leave this blank if every event has a title.",
    source: "Appointments to import",
    chooseFile: "Choose an .ics file",
    changeFile: "Choose another file",
    fileHint: "256 KB maximum.",
    readingFile: "Reading the file…",
    fileSelected: "Selected file: {name}",
    clearFile: "Remove file",
    paste: "Or paste the contents of the .ics file",
    required: "This field is required.",
    contentRequired: "Choose an .ics file or paste its contents below.",
    contentTooLarge:
      "This content is larger than 256 KB. Export a shorter period and try again.",
    contentInvalid:
      "This content is not an .ics calendar. It must contain BEGIN:VCALENDAR.",
    fileUnreadable: "Could not read this file. Choose it again.",
    submit: "Import appointments",
    submitting: "Importing…",
    resultTitle: "Import complete",
    resultNone: "No new slots were added.",
    resultSome: "The new slots are in the dashboard.",
    imported: "Imported",
    skippedDuplicates: "Duplicates skipped",
    skippedPast: "Past skipped",
    viewSlots: "View slots",
    errorInvalid:
      "The import was rejected. Check that the content is a valid .ics calendar of 256 KB or less. If some events have no title, enter a practitioner.",
    errorNotFound:
      "This service could not be found. Choose another one from the refreshed list.",
    errorUncertain:
      "We could not confirm the import. Check your connection and try again: slots already imported will be skipped.",
    errorForbidden: "You don't have access to this clinic's calendar.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorGeneric: "Something went wrong. Try again in a moment.",
  },
  billing: {
    title: "Billing",
    loading: "Loading billing…",
    refresh: "Refresh",
    refreshing: "Refreshing…",
    retry: "Try again",
    loadFailed: "Could not load billing. Check your connection and try again.",
    refreshFailed:
      "Refresh failed. The information shown may be out of date.",
    checkoutSuccess:
      "Thank you! Your subscription will be up to date in a few moments. If the status below has not changed, refresh the page.",
    checkoutCancel:
      "The payment was not completed. You can choose a plan whenever you like.",
    notConfigured:
      "Stripe is not configured in this environment yet, so online payment is unavailable for now. Your data and dashboard remain accessible.",
    ownerOnly:
      "Only the clinic owner can manage billing and the subscription. You are viewing this page in read-only mode.",
    statusTitle: "Your subscription",
    statusTrialing: "Free trial",
    statusTrialOver: "Trial ended",
    statusActive: "Active",
    statusPastDue: "Payment overdue",
    statusCanceled: "Canceled",
    trialDaysOne: "{count} day left in your free trial.",
    trialDaysMany: "{count} days left in your free trial.",
    trialOverText:
      "0 days left in your free trial. Choose a plan to keep offering cancellations to your waitlist.",
    activeText: "Your subscription is in good standing.",
    pastDueText:
      "Your last payment failed. Update your payment method to keep offering cancellations to your waitlist.",
    canceledText:
      "Your subscription is canceled. Choose a plan to subscribe again.",
    currentPlan: "Plan",
    trialEnd: "Trial ends",
    periodEnd: "Current period ends",
    planTrial: "Trial",
    planSolo: "Solo",
    planClinic: "Clinic",
    manage: "Manage billing",
    roiTitle: "What CréneauLibre brings you",
    filledSlots: "Slots filled this month",
    savedRevenue: "Revenue saved this month",
    activeWaitlist: "Clients on the waitlist",
    plansTitle: "Plans",
    priceSolo: "$29 CAD / month",
    priceClinic: "$49 CAD / month",
    current: "Current plan",
    subscribe: "Subscribe",
    managePlan: "Manage in billing portal",
    upgrade: "Upgrade",
    downgrade: "Switch to this plan",
    redirecting: "Opening Stripe…",
    errorForbidden: "You don't have access to this clinic's billing.",
    errorRateLimited: "Too many attempts. Please try again in a moment.",
    errorNetwork:
      "Could not reach the server. Check your connection and try again.",
    errorNoCustomer:
      "This clinic has no billing account yet. Choose a plan first.",
    errorAlreadySubscribed:
      "This clinic already has a running subscription. Use “Manage billing” to change plans or update your payment in the billing portal.",
    errorGeneric: "Something went wrong. Try again in a moment.",
  },
  audit: {
    title: "Audit log",
    intro: "See who did what in your clinic. Times are Toronto times.",
    loading: "Loading the audit log…",
    loadFailed:
      "Could not load the audit log. Check your connection and try again.",
    restrictedTitle: "Only the owner has access",
    restrictedText:
      "The audit log is reserved for the clinic owner. If you need something from it, please ask them.",
    backToDashboard: "Back to the dashboard",
    filtersTitle: "Filters",
    filterAction: "Action",
    allActions: "All actions",
    filterEntity: "Item type",
    allEntities: "All types",
    from: "From",
    to: "To",
    rangeInvalid: "Choose a date on or after the start date.",
    resetFilters: "Reset filters",
    eventsTitle: "Events",
    empty: "No events yet. Your team's next actions will appear here.",
    emptyFiltered: "No events match these filters.",
    columnDate: "Date and time",
    columnActor: "Actor",
    columnAction: "Action",
    columnEntity: "Item",
    columnDetails: "Details",
    system: "System",
    pagination: "Audit log pagination",
    totalOne: "{count} event",
    totalMany: "{count} events",
    pageOf: "Page {page} / {total}",
    previous: "Previous",
    next: "Next",
    actions: {
      SLOT_CREATED: "Slot created",
      SLOT_UPDATED: "Slot updated",
      SLOT_DELETED: "Slot deleted",
      SLOT_CANCELLED: "Slot cancelled",
      STAFF_INVITED: "Member invited",
      STAFF_INVITATION_REVOKED: "Invitation revoked",
      STAFF_INVITATION_ACCEPTED: "Invitation accepted",
      STAFF_REMOVED: "Member removed",
      SERVICE_CREATED: "Service created",
      SERVICE_UPDATED: "Service updated",
      SERVICE_PRICE_CHANGED: "Price changed",
      SERVICE_DELETED: "Service deleted",
      WAITLIST_ENTRY_DELETED: "Waitlist entry deleted",
    },
    entities: {
      SLOT: "Slot",
      SERVICE: "Service",
      STAFF_INVITATION: "Invitation",
      USER: "User account",
      WAITLIST_ENTRY: "Waitlist entry",
    },
    statuses: {
      BOOKED: "Booked",
      OPEN: "Open",
      CLAIMED: "Claimed",
      EXPIRED: "Expired",
      WAITING: "Waiting",
      NOTIFIED: "Notified",
      CANCELLED: "Cancelled",
      PENDING: "Pending",
      ACCEPTED: "Accepted",
      REVOKED: "Revoked",
    },
    waitlistStatuses: {
      CLAIMED: "Got a slot",
    },
    sources: {
      ICS_IMPORT: ".ics import",
    },
    priceChange: "{service}: {change}",
    minutes: "{count} min",
    offersOne: "{count} offer sent",
    offersMany: "{count} offers sent",
    serviceNumber: "Service #{id}",
  },
};

export const dictionaries = { fr, en };

export type Lang = keyof typeof dictionaries;

export const LANGS: readonly Lang[] = ["fr", "en"];
export const DEFAULT_LANG: Lang = "fr";
