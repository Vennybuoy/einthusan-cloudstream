// Use an integer for version numbers
version = 5

cloudstream {
    description = "Indian movies (Telugu, Tamil, Hindi, Malayalam, Kannada, ...) from einthusan.tv"
    authors = listOf("venkatpro")

    /**
     * Status int as one of the following:
     * 0: Down
     * 1: Ok
     * 2: Slow
     * 3: Beta-only
     **/
    status = 3

    tvTypes = listOf("Movie")
    language = "te"
    iconUrl = "https://www.google.com/s2/favicons?domain=einthusan.tv&sz=%size%"
}
