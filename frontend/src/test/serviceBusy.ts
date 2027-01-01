/** What the API answers when it has no free database connection. */
export const SERVICE_BUSY_BODY = {
  code: "SERVICE_BUSY",
  message: "Service momentanément occupé, réessayez dans quelques secondes.",
};

export const BUSY_TEXTS = {
  fr: "Service momentanément occupé, réessayez dans quelques secondes.",
  en: "The service is busy right now. Please try again in a few seconds.",
} as const;

/** When only the preview of a cancellation could not be read. */
export const BUSY_PREVIEW_TEXTS = {
  fr: "Service momentanément occupé. Seul l'aperçu est indisponible : vous pouvez réessayer, ou annuler le rendez-vous sans cet aperçu.",
  en: "The service is busy right now. Only the preview is unavailable: you can try again, or cancel the appointment without this preview.",
} as const;

/** After a dashboard action, which may have been processed. */
export const BUSY_ACTION_TEXTS = {
  fr: {
    create:
      "Service momentanément occupé. Vérifiez la liste pour éviter un doublon, puis réessayez dans quelques secondes.",
    edit: "Service momentanément occupé. Vérifiez la liste, puis réessayez dans quelques secondes.",
    slot: "Service momentanément occupé. Vérifiez le statut du créneau, puis réessayez dans quelques secondes.",
    patient:
      "Service momentanément occupé. Vérifiez le statut du patient, puis réessayez dans quelques secondes.",
    contact:
      "Service momentanément occupé. Vérifiez les coordonnées enregistrées de la clinique, puis réessayez dans quelques secondes.",
  },
  en: {
    create:
      "The service is busy right now. Check the list to avoid a duplicate, then try again in a few seconds.",
    edit: "The service is busy right now. Check the list, then try again in a few seconds.",
    slot: "The service is busy right now. Check the slot's status, then try again in a few seconds.",
    patient:
      "The service is busy right now. Check the patient's status, then try again in a few seconds.",
    contact:
      "The service is busy right now. Check the clinic's saved contact details, then try again in a few seconds.",
  },
} as const;
