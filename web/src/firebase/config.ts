import { initializeApp, getApps, type FirebaseApp } from 'firebase/app';
import { getAuth, GoogleAuthProvider, type Auth } from 'firebase/auth';
import {
  getFirestore,
  initializeFirestore,
  persistentLocalCache,
  persistentMultipleTabManager,
  type Firestore,
} from 'firebase/firestore';
import { getStorage, type FirebaseStorage } from 'firebase/storage';

export const FIREBASE_PROJECT_ID =
  import.meta.env.VITE_FIREBASE_PROJECT_ID || 'gen-lang-client-0599956093';
export const FIRESTORE_DATABASE_ID =
  import.meta.env.VITE_FIRESTORE_DATABASE_ID ||
  'ai-studio-android-vidyasag-4b19f96c-1702-43d5-affe-4efa8212039d';
export const FIREBASE_STORAGE_BUCKET =
  import.meta.env.VITE_FIREBASE_STORAGE_BUCKET || 'gen-lang-client-0599956093.firebasestorage.app';
export const BOOTSTRAPPED_ADMIN_EMAIL = 'dasguptakoushik682@gmail.com';

// Public Firebase client configuration matching project 992149417896.
// Security is enforced server-side by firestore.rules and storage.rules.
const FALLBACK_FIREBASE_CONFIG = {
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY || 'AIzaSyB7rsXBHbXXiyTnepSHxxkIegxXI0au0bI',
  authDomain:
    import.meta.env.VITE_FIREBASE_AUTH_DOMAIN || 'gen-lang-client-0599956093.firebaseapp.com',
  projectId: FIREBASE_PROJECT_ID,
  storageBucket: FIREBASE_STORAGE_BUCKET,
  messagingSenderId: import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID || '992149417896',
  appId:
    import.meta.env.VITE_FIREBASE_APP_ID || '1:992149417896:web:vidyasagarcompanion01',
};

export interface FirebaseBundle {
  app: FirebaseApp;
  auth: Auth;
  db: Firestore;
  storage: FirebaseStorage;
  googleProvider: GoogleAuthProvider;
  configSource: 'hosting-init' | 'env-fallback';
}

let cachedBundle: FirebaseBundle | null = null;
let initPromise: Promise<FirebaseBundle> | null = null;

async function resolveFirebaseConfig(): Promise<{
  config: typeof FALLBACK_FIREBASE_CONFIG;
  source: 'hosting-init' | 'env-fallback';
}> {
  if (typeof window !== 'undefined' && !import.meta.env.VITE_FIREBASE_APP_ID) {
    const host = window.location.hostname;
    const isFirebaseHost = host.endsWith('.web.app') || host.endsWith('.firebaseapp.com');
    if (isFirebaseHost) {
      try {
        const resp = await fetch('/__/firebase/init.json', { cache: 'no-store' });
        const contentType = resp.headers.get('content-type') || '';
        if (resp.ok && contentType.includes('application/json')) {
          const json = (await resp.json()) as Partial<typeof FALLBACK_FIREBASE_CONFIG>;
          if (json.apiKey && json.projectId) {
            return {
              config: {
                ...FALLBACK_FIREBASE_CONFIG,
                ...json,
                projectId: json.projectId || FIREBASE_PROJECT_ID,
                storageBucket: json.storageBucket || FIREBASE_STORAGE_BUCKET,
              },
              source: 'hosting-init',
            };
          }
        }
      } catch {
        // Fall back cleanly when Hosting init JSON is absent.
      }
    }
  }
  return { config: FALLBACK_FIREBASE_CONFIG, source: 'env-fallback' };
}

export async function getFirebaseBundle(): Promise<FirebaseBundle> {
  if (cachedBundle) return cachedBundle;
  if (initPromise) return initPromise;

  initPromise = (async () => {
    const { config, source } = await resolveFirebaseConfig();
    const existing = getApps()[0];
    const app = existing ?? initializeApp(config);

    const auth = getAuth(app);
    const googleProvider = new GoogleAuthProvider();
    googleProvider.setCustomParameters({ prompt: 'select_account' });

    let db: Firestore;
    try {
      db = initializeFirestore(
        app,
        {
          localCache: persistentLocalCache({
            tabManager: persistentMultipleTabManager(),
          }),
        },
        FIRESTORE_DATABASE_ID
      );
    } catch {
      db = getFirestore(app, FIRESTORE_DATABASE_ID);
    }

    const storage = getStorage(app, `gs://${FIREBASE_STORAGE_BUCKET}`);

    cachedBundle = {
      app,
      auth,
      db,
      storage,
      googleProvider,
      configSource: source,
    };
    return cachedBundle;
  })();

  return initPromise;
}
