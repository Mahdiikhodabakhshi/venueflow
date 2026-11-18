# Event Visual Assets

All local assets in `frontend/public/assets/events/` are sourced strictly from this repository so VenueFlow never hotlinks external URLs:

| File | Source | License / Attribution |
| --- | --- | --- |
| `event-jazz-rooftop.jpg` | Cropped photographic region from repository root `style.jpg` (`38, 126, 860x370`) | Repository visual design reference (`style.jpg`), local project asset |
| `event-concert-lights.jpg` | Cropped photographic region from repository root `style.jpg` (`958, 362, 138x76`) | Repository visual design reference (`style.jpg`), local project asset |
| `event-comedy-stage.jpg` | Cropped photographic region from repository root `style.jpg` (`958, 472, 138x76`) | Repository visual design reference (`style.jpg`), local project asset |
| `event-candlelight-strings.jpg` | Cropped photographic region from repository root `style.jpg` (`958, 586, 138x76`) | Repository visual design reference (`style.jpg`), local project asset |
| `event-festival-crowd.jpg` | Cropped photographic region from repository root `style.jpg` (`52, 800, 224x146`) | Repository visual design reference (`style.jpg`), local project asset |
| `event-immersive-art.jpg` | Cropped photographic region from repository root `style.jpg` (`556, 800, 186x146`) | Repository visual design reference (`style.jpg`), local project asset |
| `event-sunset-terrace.jpg` | Cropped photographic region from repository root `style.jpg` (`1052, 800, 186x146`) | Repository visual design reference (`style.jpg`), local project asset |
| `event-fallback.svg` | Custom inline vector illustration authored in-repo using the VenueFlow palette (`#14213D`, `#FCA311`, `#E5E5E5`) | Repository local asset |

If an event record provides an explicit `imageUrl` from the backend in the future, `resolveEventImage()` renders that real event image first and falls back to `event-fallback.svg` on load errors.
