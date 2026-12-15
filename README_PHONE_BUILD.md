# മൊബൈൽ മാത്രം ഉപയോഗിച്ച് GitHub-ൽ APK ഉണ്ടാക്കുന്ന വിധം (No PC Needed!)

ഈ സിപ്പ് ഫയലിൽ **Standalone Mode (PC ഇല്ലാതെ ഉപയോഗിക്കാം)** + **PCVR Connect Mode (PC കണക്ട് ചെയ്തും ഉപയോഗിക്കാം)** ഉള്ള കംപ്ലീറ്റ് Android പ്രൊജക്റ്റും, GitHub-ൽ ഓട്ടോമാറ്റിക് ആയി APK കംപൈൽ ചെയ്യുന്ന **GitHub Actions** ഫയലും ഉണ്ട്.

## Step-by-Step (നിന്റെ ഫോണിൽ തന്നെ ചെയ്യാം):

### 1. GitHub-ൽ ഒരു പുതിയ Repository ഉണ്ടാക്കുക
1. ഫോണിലെ Chrome ബ്രൗസറിൽ `https://github.com` തുറന്ന് ലോഗിൻ ചെയ്യുക.
2. മുകളിലുള്ള `+` ബട്ടൺ → **New repository** ക്ലിക്ക് ചെയ്യുക.
3. പേര് നൽകുക (ഉദാ: `VibeVR-Pro`), **Public** അല്ലെങ്കിൽ **Private** തിരഞ്ഞെടുക്കുക, **Add a README file** ടിക്ക് ചെയ്യുക → **Create repository**.

### 2. ഈ ഫയലുകൾ GitHub-ലേക്ക് അപ്‌ലോഡ് ചെയ്യുക
- **എളുപ്പവഴി (Termux / Git ഉണ്ടെങ്കിൽ):** ഈ സിപ്പ് എക്സ്ട്രാക്റ്റ് ചെയ്ത ഫോൾഡറിൽ `git init`, `git add .`, `git commit -m "init"`, `git push` ചെയ്യുക.
- **ബ്രൗസർ വഴി (Chrome Desktop Site):**
  1. Chrome മെനുവിൽ **Desktop site** ഓൺ ആക്കുക.
  2. GitHub repo-യിൽ **Add file → Upload files** ക്ലിക്ക് ചെയ്ത് എക്സ്ട്രാക്റ്റ് ചെയ്ത ഫയലുകൾ (`.github/workflows/build-apk.yml` ഉൾപ്പെടെ!) അപ്‌ലോഡ് ചെയ്ത് **Commit changes** അമർത്തുക.
  *(ശ്രദ്ധിക്കുക: `.github` ഒരു hidden folder ആയതുകൊണ്ട് ഫോണിൽ അത് കാണാൻ ഫയൽ മാനേജറിൽ "Show hidden files" ഓൺ ആക്കണം).*

### 3. APK ഓട്ടോമാറ്റിക് ആയി കംപൈൽ ആകും!
1. അപ്‌ലോഡ് ചെയ്ത ഉടൻ GitHub repo-യിലെ **Actions** ടാബ് തുറക്കുക.
2. **Build VibeVR Pro APK** എന്ന വർക്ക്ഫ്ലോ ഓടുന്നത് കാണാം (ഏകദേശം 2–3 മിനിറ്റ് എടുക്കും).
3. പച്ച ടിക്ക് (✅) വരുമ്പോൾ അതിൽ ക്ലിക്ക് ചെയ്ത് താഴെ **Artifacts** ഭാഗത്ത് നിന്ന് **`VibeVR-Pro-APK`** ഡൗൺലോഡ് ചെയ്യുക!
4. ആ സിപ്പ് അൺസിപ്പ് ചെയ്താൽ **`app-debug.apk`** കിട്ടും — അത് ഫോണിൽ ഇൻസ്റ്റാൾ ചെയ്ത് നേരെ VR ബോക്സിൽ വെച്ച് ഉപയോഗിക്കാം!
