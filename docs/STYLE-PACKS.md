# Style packs

A style pack gives Previewarr's home screen tiles your own pictures. It's one small JSON file that you put online
(GitHub is easiest: use the file's **Raw** link), and anyone can add it in Previewarr:
**Customise home screen → Layout → Style pack → Add a pack…**, then type or say the link.

When a pack is added, its file and all its pictures are downloaded and kept on the box, so it keeps working even if
the links stop working later. While a pack is chosen it takes the place of Tile style.

## The file

```json
{
  "name": "My style",
  "author": "Your name",
  "tiles": {
    "Live TV":  { "image": "https://example.com/live-tv.webp", "focus": "https://example.com/live-tv.gif" },
    "Netflix":  { "image": "https://example.com/netflix.webp" },
    "Music":    { "image": "https://example.com/music.png", "showName": true },
    "default":  { "image": "https://example.com/plain.webp" }
  }
}
```

- **name** – what the pack is called in Settings (up to 40 characters).
- **author** – optional, who made it.
- **tiles** – one entry per tile, by the tile's name as it shows on the home screen ("Live TV", "Discover Movies",
  "Library", "Music", "Sports", a streaming service's name such as "Netflix", an app's name, a pinned library's name).
  Capitals, spaces and punctuation don't matter: "live tv" and "LiveTV" both match Live TV.
  - **image** – the tile's picture.
  - **focus** – optional: an animated picture (GIF or animated WebP) shown while the tile is highlighted.
  - **showName** – optional: `true` writes the tile's name over the picture.
- **default** – the picture for every tile the pack doesn't name. Those tiles get their name written over it, so no
  tile is ever left out.

## A pack as a file

A pack can also be a **.zip** copied onto the box (a USB stick, a file manager, or sent over the network):
**Style pack → Add from a file…** opens the box's file picker. The .zip holds the pack's JSON file (call it
`pack.json`) and its pictures, and the JSON names each picture by its name in the .zip instead of a link:

```json
{ "name": "My style", "tiles": { "Live TV": { "image": "live-tv.webp", "focus": "live-tv.gif" }, "default": { "image": "plain.webp" } } }
```

Folders inside the .zip are fine (`"image": "tiles/music.png"`). Links and file names can be mixed in one pack.
Some boxes have no file picker; on those, add the pack by its link.

## Pictures

- Links must start with `https://` (or, in a .zip, be the picture's name in it).
- Tiles are 16:9-ish (about 2:1 wide), shown about 312×176 pixels on a 1080p TV; 640×360 pictures look sharp
  and stay small. Pictures are cropped to fill the tile.
- PNG, JPEG or WebP for **image**; GIF or animated WebP for **focus**.
- Up to 80 tiles per pack, each picture up to 4 MB, the JSON file up to 512 KB (a .zip up to 80 MB in all).

Only use pictures you have the right to share. Logos belong to their owners.
