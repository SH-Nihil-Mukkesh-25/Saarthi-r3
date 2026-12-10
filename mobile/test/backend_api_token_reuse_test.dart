import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/backend_api.dart';

/// Fake backend that accepts only tokens it issued and counts registrations.
class _FakeBackend {
  int registrations = 0;
  final Set<String> validTokens = {};

  late final MockClient client = MockClient((request) async {
    final path = request.url.path;
    if (path == '/v1/health/live' || path == '/v1/health/ready') {
      return http.Response(jsonEncode({'status': 'ok', 'degraded': false}), 200);
    }
    if (path == '/v1/devices/register') {
      registrations++;
      final token = 'tok_$registrations';
      validTokens.add(token);
      return http.Response(jsonEncode({'device_token': token}), 201);
    }
    if (path == '/v1/sessions') {
      final auth = request.headers['Authorization'] ?? '';
      final token = auth.replaceFirst('Bearer ', '');
      if (!validTokens.contains(token)) return http.Response('no', 401);
      return http.Response(jsonEncode({'session_id': 'sess_$token'}), 201);
    }
    return http.Response('not found', 404);
  });
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('a restarted app reuses the saved device token instead of registering again',
      () async {
    final backend = _FakeBackend();
    final store = MemoryDeviceTokenStore();

    final firstRun = SaarthiBackendApi(
        client: backend.client, isEmulatorOverride: false, tokenStore: store);
    await firstRun.prepareVoice(AppLanguage.en);
    expect(firstRun.deviceJwt, 'tok_1');

    final secondRun = SaarthiBackendApi(
        client: backend.client, isEmulatorOverride: false, tokenStore: store);
    await secondRun.prepareVoice(AppLanguage.en);

    expect(backend.registrations, 1);
    expect(secondRun.deviceJwt, 'tok_1');
    expect(secondRun.sessionId, 'sess_tok_1');
  });

  test('a saved token the server rejects is dropped and the app registers again',
      () async {
    final backend = _FakeBackend();
    final store = MemoryDeviceTokenStore();
    await store.write('http://localhost:8010', 'tok_stale');
    await store.write('http://localhost:8000', 'tok_stale');

    final api = SaarthiBackendApi(
        client: backend.client, isEmulatorOverride: false, tokenStore: store);
    await api.prepareVoice(AppLanguage.en);

    expect(backend.registrations, 1);
    expect(api.deviceJwt, 'tok_1');
    expect(api.sessionId, 'sess_tok_1');
    expect(await store.read(api.activeBase!), 'tok_1');
  });
}
