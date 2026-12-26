package io.github.warren.namedrop.mycard

/**
 * The services the social-profile menu offers. [type] is the vCard X-SOCIALPROFILE type (the name
 * an iPhone knows the service by), [url] the profile link for a username.
 */
enum class SocialService(val type: String, val title: String, private val url: String) {
    TWITTER("twitter", "Twitter", "https://x.com/%s"),
    INSTAGRAM("instagram", "Instagram", "https://www.instagram.com/%s"),
    LINKEDIN("linkedin", "LinkedIn", "https://www.linkedin.com/in/%s"),
    FACEBOOK("facebook", "Facebook", "https://www.facebook.com/%s"),
    TIKTOK("tiktok", "TikTok", "https://www.tiktok.com/@%s"),
    THREADS("threads", "Threads", "https://www.threads.net/@%s"),
    BLUESKY("bluesky", "Bluesky", "https://bsky.app/profile/%s"),
    GITHUB("github", "GitHub", "https://github.com/%s");

    fun link(user: String) = url.format(user)

    companion object {
        fun of(type: String) = entries.firstOrNull { it.type.equals(type, ignoreCase = true) }

        /** What to call a service in the editor: the menu's name, or the vCard's own for others. */
        fun title(type: String) = of(type)?.title ?: type.replaceFirstChar { it.uppercase() }
    }
}
