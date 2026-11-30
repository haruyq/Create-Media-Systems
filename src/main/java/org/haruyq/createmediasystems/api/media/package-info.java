/**
 * What media sources play, for mods that follow it (a light show, a visualiser): which track and how far in on the
 * server ({@link org.haruyq.createmediasystems.api.media.MediaSources}), its sound and pictures as a client plays them
 * ({@link org.haruyq.createmediasystems.api.media.client.MediaPlaybacks}). And for a mod whose own block plays media
 * to CMS's speakers and displays: {@link org.haruyq.createmediasystems.api.media.MediaBlock}. Sound a mod hands CMS
 * itself rather than as a web address, live or as a file: {@link org.haruyq.createmediasystems.api.media.RawAudio}.
 *
 * <p>For a mod that runs CMS's own blocks as a player's controls do: a source's transport, volume and disc
 * ({@link org.haruyq.createmediasystems.api.media.MediaSources}), discs made with links on them
 * ({@link org.haruyq.createmediasystems.api.media.MediaDiscs}), whether a link is allowed
 * ({@link org.haruyq.createmediasystems.api.media.MediaLinks}), speakers and jukeboxes' range
 * ({@link org.haruyq.createmediasystems.api.media.Speakers}), displays and image viewers
 * ({@link org.haruyq.createmediasystems.api.media.Displays}), line mixers and equalizers
 * ({@link org.haruyq.createmediasystems.api.media.SoundDesks}) and soundproofing
 * ({@link org.haruyq.createmediasystems.api.media.Soundproofing}). Each checks what the block's own controls check
 * (the server's allowed links, how far a link reaches), but not who may build there: that is the calling mod's.
 */
package org.haruyq.createmediasystems.api.media;
