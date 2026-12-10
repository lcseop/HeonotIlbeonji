import { adminReady, makeDeviceSession, privateJson, validBearer } from '@/lib/admin';
import { pickupDb, serverSettings } from '@/lib/admin-runtime';

// Upgrade an existing, still-valid login without asking for the password again.
export async function POST(request: Request) {
  const settings = serverSettings();
  if (!adminReady(settings, pickupDb())) return privateJson({ message: '관리자 앱 설정이 완료되지 않았습니다.' }, 503);
  if (!await validBearer(request, settings.ADMIN_SESSION_SECRET)) return privateJson({ message: '다시 로그인해 주세요.' }, 401);
  const current = request.headers.get('authorization')!.slice(7);
  return privateJson({ token: current.startsWith('device.') ? current : await makeDeviceSession(settings.ADMIN_SESSION_SECRET!), expiresInDays: null });
}
