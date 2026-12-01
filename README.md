# Einthusan CloudStream extension

A [CloudStream](https://github.com/recloudstream/cloudstream) plugin repo for einthusan.tv.

## Status

- Home page (Popular / Recently added by language): done
- Search (all languages): done
- Movie details (poster, year, plot, cast, trailer): done
- Playback (HLS + MP4 links): implemented, **not yet tested in the app**

## Build & install

You don't need Java or Android Studio locally. GitHub Actions builds the plugin.

1. Create an empty public GitHub repo and push this folder to its `main` branch.
2. Create an empty `builds` branch (the workflow writes the built `.cs3` files there):
   ```bash
   git checkout --orphan builds && git rm -rf . && git commit --allow-empty -m init && git push origin builds && git checkout main
   ```
3. Each push to `main` builds the plugin. When it finishes, the plugin list is at:
   `https://raw.githubusercontent.com/<you>/<repo>/builds/plugins.json`
4. Add a `repo.json` file on `main`:
   ```json
   {
     "name": "Einthusan",
     "description": "Einthusan plugin",
     "manifestVersion": 1,
     "pluginLists": ["https://raw.githubusercontent.com/<you>/<repo>/builds/plugins.json"]
   }
   ```
5. In CloudStream: Settings → Extensions → Add repository → paste
   `https://raw.githubusercontent.com/<you>/<repo>/main/repo.json`, then install **Einthusan**.
