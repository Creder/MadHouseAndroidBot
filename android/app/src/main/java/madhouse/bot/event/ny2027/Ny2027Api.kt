package madhouse.bot.event.ny2027

internal fun santaPath(eventId: String) = "/api/events/$eventId/santa"

internal fun giftPath(eventId: String) = "/api/events/$eventId/gift"

internal fun fightPath(eventId: String, fightId: String) =
    "/api/events/$eventId/santa/fights/$fightId"