import 'dart:ui';
import 'dart:convert';
import 'dart:io';
import 'dart:async';
import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;
import 'package:shared_preferences/shared_preferences.dart';
import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:flutter_background_service/flutter_background_service.dart';
import 'package:flutter_background_service_android/flutter_background_service_android.dart';

Future<bool> hasInternet() async {
  try {
    final result = await InternetAddress.lookup('google.com').timeout(const Duration(seconds: 4));
    return result.isNotEmpty && result[0].rawAddress.isNotEmpty;
  } catch (_) { return false; }
}

const notificationChannelId = 'proxy_foreground';

Future<void> initializeService() async {
  final service = FlutterBackgroundService();
  await service.configure(
    androidConfiguration: AndroidConfiguration(
      onStart: onStart,
      autoStart: false,
      isForegroundMode: true,
      notificationChannelId: notificationChannelId,
      initialNotificationTitle: 'ملك البروكسي يعمل',
      initialNotificationContent: 'بانتظار الاتصال بالإنترنت...',
      foregroundServiceNotificationId: 888,
      foregroundServiceTypes: [AndroidForegroundType.dataSync],
    ),
    iosConfiguration: IosConfiguration(),
  );
}

@pragma('vm:entry-point')
void onStart(ServiceInstance service) async {
  WidgetsFlutterBinding.ensureInitialized();
  DartPluginRegistrant.ensureInitialized();

  if (service is AndroidServiceInstance) {
    service.on('setAsForeground').listen((event) => service.setAsForegroundService());
    service.on('setAsBackground').listen((event) => service.setAsBackgroundService());
  }
  service.on('stopService').listen((event) => service.stopSelf());

  final prefs = await SharedPreferences.getInstance();
  final notifier = ProxyNotifier();
  await notifier.init();

  Timer.periodic(const Duration(minutes: 10), (timer) async {
    if (!await hasInternet()) {
      if (service is AndroidServiceInstance) {
        service.setForegroundNotificationInfo(title: "لا يوجد إنترنت ❌", content: "بانتظار عودة الشبكة...");
      }
      return;
    }

    if (service is AndroidServiceInstance) {
      service.setForegroundNotificationInfo(title: "جاري فحص البروكسيات... 🔍", content: "فحص تلقائي في الخلفية");
    }

    final raw = prefs.getStringList('allProxies') ?? [];
    final workingRaw = prefs.getStringList('working') ?? [];
    final workingSet = workingRaw.map((e) => jsonDecode(e)['ip'].toString() + ':' + jsonDecode(e)['port'].toString()).toSet();
    
    if (raw.isEmpty) return;
    List<ProxyItem> proxies = raw.map((e) => ProxyItem.fromJson(jsonDecode(e))).toList();
    proxies.shuffle();
    
    for (int i = 0; i < proxies.length; i += 50) {
      final batch = proxies.skip(i).take(50).toList();
      await Future.wait(batch.map((p) async {
        if (workingSet.contains(p.address)) return;
        final ok = await testProxy(p, 'https://httpbin.org/ip');
        if (ok) {
          workingSet.add(p.address);
          workingRaw.add(jsonEncode(p.toJson()));
          await prefs.setStringList('working', workingRaw);
          await notifier.showWorking(p.address, p.latency);
        }
      }));
      if (i > 500) break; 
    }
  });
}

class ProxyNotifier {
  final FlutterLocalNotificationsPlugin _plugin = FlutterLocalNotificationsPlugin();
  Future<void> init() async {
    const initAndroid = AndroidInitializationSettings('@mipmap/ic_launcher');
    const init = InitializationSettings(android: initAndroid);
    await _plugin.initialize(init);
    try {
      await _plugin.resolvePlatformSpecificImplementation<AndroidFlutterLocalNotificationsPlugin>()?.requestNotificationsPermission();
    } catch (_) {}
  }
  Future<void> showWorking(String proxy, double ms) async {
    const android = AndroidNotificationDetails('proxy_working', 'بروكسي شغال', importance: Importance.high, priority: Priority.high);
    await _plugin.show(proxy.hashCode, '✅ بروكسي شغال', '$proxy • ${ms.toStringAsFixed(0)}ms', NotificationDetails(android: android));
  }
}

class ProxyItem {
  final String ip, port, protocol, country, countryCode;
  double latency;
  ProxyItem({required this.ip, required this.port, required this.protocol, this.country = '', this.countryCode = '', this.latency = 0});
  String get address => '$ip:$port';
  String get flag {
    if (countryCode.length != 2) return '🌐';
    try { return String.fromCharCodes(countryCode.toUpperCase().codeUnits.map((c) => c + 127397)); } catch (_) { return '🌐'; }
  }
  Map<String, dynamic> toJson() => {'ip': ip, 'port': port, 'protocol': protocol, 'country': country, 'countryCode': countryCode, 'latency': latency};
  factory ProxyItem.fromJson(Map<String, dynamic> j) => ProxyItem(ip: j['ip'] ?? '', port: j['port'] ?? '', protocol: j['protocol'] ?? 'http', country: j['country'] ?? '', countryCode: j['countryCode'] ?? '', latency: (j['latency'] ?? 0).toDouble());
}

Future<bool> testProxy(ProxyItem p, String url) async {
  final sw = Stopwatch()..start();
  try {
    final client = HttpClient();
    client.findProxy = (_) => 'PROXY ${p.address}';
    client.connectionTimeout = const Duration(seconds: 8);
    final req = await client.getUrl(Uri.parse(url));
    final resp = await req.close().timeout(const Duration(seconds: 8));
    await resp.drain();
    sw.stop();
    if (resp.statusCode >= 200 && resp.statusCode < 400) {
      p.latency = sw.elapsedMilliseconds.toDouble();
      return true;
    }
  } catch (_) {}
  return false;
}

const List<String> sources = [
  'https://cdn.jsdelivr.net/gh/proxyscrape/free-proxy-list@main/proxies/all/data.json',
  'https://raw.githubusercontent.com/stormsia/proxy-list/main/data/proxies.json',
  'https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/http.txt',
  'https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks4.txt',
  'https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/http.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks4.txt',
  'https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt',
  'https://raw.githubusercontent.com/clarketm/proxy-list/master/proxy-list-raw.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/http.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/socks4.txt',
  'https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/socks5.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/http.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/socks4.txt',
  'https://raw.githubusercontent.com/mmpx12/proxy-list/master/socks5.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/HTTPS_RAW.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/SOCKS4_RAW.txt',
  'https://raw.githubusercontent.com/roosterkid/openproxylist/main/SOCKS5_RAW.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/http.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/socks4.txt',
  'https://raw.githubusercontent.com/yemixzy/proxy-list/main/proxies/socks5.txt',
  'https://raw.githubusercontent.com/zevtyardt/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/zevtyardt/proxy-list/main/socks4.txt',
  'https://raw.githubusercontent.com/zevtyardt/proxy-list/main/socks5.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/http.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/https.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/socks4.txt',
  'https://raw.githubusercontent.com/Zaeem20/FREE_PROXIES_LIST/master/socks5.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/socks4.txt',
  'https://raw.githubusercontent.com/prxchk/proxy-list/main/socks5.txt',
  'https://raw.githubusercontent.com/sunny9577/proxy-scraper/master/proxies.txt',
  'https://raw.githubusercontent.com/hookzof/socks5_list/master/proxy.txt',
  'https://raw.githubusercontent.com/BlackSnowDot/proxylist/main/http.txt',
  'https://raw.githubusercontent.com/BlackSnowDot/proxylist/main/socks4.txt',
  'https://raw.githubusercontent.com/BlackSnowDot/proxylist/main/socks5.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/http.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/socks4.txt',
  'https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/socks5.txt',
  'https://raw.githubusercontent.com/elliottophellia/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/elliottophellia/proxy-list/main/socks4.txt',
  'https://raw.githubusercontent.com/elliottophellia/proxy-list/main/socks5.txt',
  'https://raw.githubusercontent.com/MuRongPIG/Proxy-Master/main/http.txt',
  'https://raw.githubusercontent.com/MuRongPIG/Proxy-Master/main/socks4.txt',
  'https://raw.githubusercontent.com/MuRongPIG/Proxy-Master/main/socks5.txt',
  'https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/http.txt',
  'https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/socks4.txt',
  'https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/socks5.txt',
  'https://raw.githubusercontent.com/proxy4parsing/proxy-list/main/http.txt',
  'https://raw.githubusercontent.com/proxy4parsing/proxy-list/main/socks4.txt',
];

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await initializeService();
  final notifier = ProxyNotifier();
  await notifier.init();
  runApp(ProxyApp(notifier: notifier));
}

class ProxyApp extends StatefulWidget {
  final ProxyNotifier notifier;
  const ProxyApp({super.key, required this.notifier});
  @override
  State<ProxyApp> createState() => _ProxyAppState();
}

class _ProxyAppState extends State<ProxyApp> {
  List<ProxyItem> _all = [], _displayed = [], _working = [];
  bool _loading = false;
  String _filter = 'all', _checking = '';
  int _currentPage = 1;
  static const int _itemsPerPage = 1000;
  int _totalPages = 1;
  String _testUrl = 'https://httpbin.org/ip';
  bool _isBgRunning = false;

  @override
  void initState() {
    super.initState();
    _loadSaved();
    _fetchFast();
  }

  Future<void> _loadSaved() async {
    final prefs = await SharedPreferences.getInstance();
    _working = (prefs.getStringList('working') ?? []).map((e) => ProxyItem.fromJson(jsonDecode(e))).toList();
    _all = (prefs.getStringList('allProxies') ?? []).map((e) => ProxyItem.fromJson(jsonDecode(e))).toList();
    if (_all.isNotEmpty) _apply();
    setState(() {});
  }

  Future<void> _saveWorking() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setStringList('working', _working.map((p) => jsonEncode(p.toJson())).toList());
  }

  Future<void> _fetchFast() async {
    if (!await hasInternet()) {
      if (mounted) ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('لا يوجد اتصال بالإنترنت! سيتم عرض المحفوظ مسبقاً.')));
      return;
    }

    setState(() => _loading = true);
    final list = <ProxyItem>[];
    final seen = <String>{};

    await Future.wait(sources.map((url) async {
      try {
        final res = await http.get(Uri.parse(url)).timeout(const Duration(seconds: 10));
        if (res.statusCode == 200) {
          if (url.endsWith('.json')) {
            final data = jsonDecode(res.body);
            if (data is List) {
              for (final e in data) {
                if (e is Map) {
                  // إصلاح قراءة البيانات من ProxyScrape (تأتي في حقل proxy كـ IP:Port)
                  final proxyStr = e['proxy']?.toString() ?? '';
                  final ip = e['ip']?.toString() ?? (proxyStr.contains(':') ? proxyStr.split(':')[0] : '');
                  final port = e['port']?.toString() ?? (proxyStr.contains(':') ? proxyStr.split(':')[1] : '');
                  
                  if (ip.isNotEmpty && port.isNotEmpty && seen.add('$ip:$port')) {
                    list.add(ProxyItem(
                      ip: ip, port: port, 
                      protocol: e['protocol']?.toString() ?? 'http', 
                      country: e['country']?.toString() ?? '', 
                      countryCode: e['country_code']?.toString() ?? e['countryCode']?.toString() ?? '', 
                      latency: (e['latency_ms'] ?? 0).toDouble()
                    ));
                  }
                }
              }
            }
          } else {
            final lines = res.body.split('\n');
            for (final line in lines) {
              final clean = line.trim();
              if (clean.contains(':') && !clean.contains('#')) {
                if (seen.add(clean)) {
                  final parts = clean.split(':');
                  final proto = url.contains('socks5') ? 'socks5' : (url.contains('socks4') ? 'socks4' : 'http');
                  list.add(ProxyItem(ip: parts[0], port: parts[1], protocol: proto));
                }
              }
            }
          }
        }
      } catch (_) {}
    }));

    if (list.isNotEmpty) {
      _all = list;
      final prefs = await SharedPreferences.getInstance();
      await prefs.setStringList('allProxies', _all.map((p) => jsonEncode(p.toJson())).toList());
      _apply();
    }
    setState(() => _loading = false);
  }

  void _apply() {
    var src = _all;
    if (_filter == 'eg') src = src.where((p) => p.countryCode.toUpperCase() == 'EG').toList();
    else if (_filter == 'arab') {
      const arab = {'EG','SA','AE','KW','QA','BH','OM','JO','LB','IQ','SY','YE','SD','LY','TN','DZ','MA','MR','SO','DJ','KM','PS'};
      src = src.where((p) => arab.contains(p.countryCode.toUpperCase())).toList();
    }
    _totalPages = (src.length / _itemsPerPage).ceil().clamp(1, 999999);
    _currentPage = _currentPage.clamp(1, _totalPages);
    final start = (_currentPage - 1) * _itemsPerPage;
    final end = (_currentPage * _itemsPerPage).clamp(0, src.length);
    _displayed = src.sublist(start, end);
    setState(() {});
  }

  Future<void> _checkAllFast() async {
    if (!await hasInternet()) {
      if (mounted) ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('❌ لا يوجد اتصال بالإنترنت. تم إيقاف الفحص لحماية قائمتك.'), backgroundColor: Colors.red));
      return;
    }

    setState(() => _loading = true);
    final listToCheck = List<ProxyItem>.from(_displayed);
    for (int i = 0; i < listToCheck.length; i += 50) {
      final batch = listToCheck.skip(i).take(50).toList();
      await Future.wait(batch.map((p) async {
        final ok = await testProxy(p, _testUrl);
        if (ok) {
          if (!_working.any((w) => w.address == p.address)) {
            _working.add(p);
            await _saveWorking();
            widget.notifier.showWorking(p.address, p.latency);
          }
        } else {
          _all.removeWhere((x) => x.address == p.address);
        }
      }));
      _apply();
    }
    setState(() => _loading = false);
  }

  Future<void> _checkSingle(ProxyItem p) async {
    if (!await hasInternet()) {
      if (mounted) ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('❌ لا يوجد إنترنت للفحص')));
      return;
    }
    setState(() => _checking = p.address);
    final ok = await testProxy(p, _testUrl);
    setState(() => _checking = '');
    
    if (mounted) {
      if (ok) {
        if (!_working.any((w) => w.address == p.address)) {
          _working.add(p);
          await _saveWorking();
          widget.notifier.showWorking(p.address, p.latency);
        }
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('✅ شغال • ${p.latency.toStringAsFixed(0)}ms'), backgroundColor: Colors.green));
      } else {
        _all.removeWhere((x) => x.address == p.address);
        _apply();
        ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('❌ غير شغال، تم مسحه'), backgroundColor: Colors.red));
      }
    }
  }

  void _copy(String t) => ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('تم النسخ: $t')));

  void _showTestUrlDialog() {
    final controller = TextEditingController(text: _testUrl);
    showDialog(context: context, builder: (ctx) => AlertDialog(
      title: const Text('الموقع المستهدف للاختبار'),
      content: TextField(controller: controller),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('إلغاء')),
        FilledButton(onPressed: () { setState(() => _testUrl = controller.text); Navigator.pop(ctx); }, child: const Text('حفظ')),
      ],
    ));
  }

  void _toggleBackground() {
    final service = FlutterBackgroundService();
    if (_isBgRunning) {
      service.invoke('stopService');
      setState(() => _isBgRunning = false);
    } else {
      service.startService();
      setState(() => _isBgRunning = true);
      if (mounted) ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('تم تشغيل الفحص في الخلفية، يمكنك إغلاق التطبيق الآن')));
    }
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: ThemeData(useMaterial3: true, colorSchemeSeed: Colors.teal, brightness: Brightness.dark),
      home: Scaffold(
        appBar: AppBar(
          title: const Text('ملك البروكسي 👑'),
          actions: [
            IconButton(icon: const Icon(Icons.link), onPressed: _showTestUrlDialog, tooltip: 'تغيير الموقع'),
            IconButton(icon: const Icon(Icons.refresh), onPressed: _fetchFast),
          ],
        ),
        drawer: Drawer(child: ListView(children: [
          DrawerHeader(decoration: BoxDecoration(color: Theme.of(context).colorScheme.primaryContainer), child: Center(child: Text('القوائم (${_all.length})', style: const TextStyle(fontSize: 20)))),
          ListTile(leading: const Icon(Icons.public), title: const Text('كل البروكسيات'), selected: _filter == 'all', onTap: () { setState(() { _filter = 'all'; _currentPage = 1; }); _apply(); Navigator.pop(context); }),
          ListTile(leading: const Text('🇪🇬', style: TextStyle(fontSize: 22)), title: const Text('بروكسيات مصرية فقط'), selected: _filter == 'eg', onTap: () { setState(() { _filter = 'eg'; _currentPage = 1; }); _apply(); Navigator.pop(context); }),
          ListTile(leading: const Text('🌍', style: TextStyle(fontSize: 22)), title: const Text('بروكسيات عربية'), selected: _filter == 'arab', onTap: () { setState(() { _filter = 'arab'; _currentPage = 1; }); _apply(); Navigator.pop(context); }),
          const Divider(),
          ListTile(leading: const Icon(Icons.check_circle, color: Colors.green), title: Text('الشغالة (${_working.length})'), onTap: () {
            Navigator.pop(context);
            Navigator.push(context, MaterialPageRoute(builder: (_) => WorkingPage(working: _working, onCopy: _copy, onTest: testProxy, notifier: widget.notifier, testUrl: _testUrl)));
          }),
          const Divider(),
          ListTile(
            leading: const Icon(Icons.timer),
            title: const Text('فحص في الخلفية (24/7)'),
            trailing: Switch(value: _isBgRunning, onChanged: (_) => _toggleBackground()),
            onTap: _toggleBackground,
          ),
          ListTile(leading: const Icon(Icons.tune), title: const Text('اختبار مخصص لموقع'), onTap: () {
            Navigator.pop(context);
            Navigator.push(context, MaterialPageRoute(builder: (_) => CustomTestPage()));
          }),
        ])),
        body: Column(children: [
          if (_loading) const LinearProgressIndicator(),
          Padding(padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4), child: Row(children: [
            Text('$_currentPage / $_totalPages', style: const TextStyle(fontSize: 14)),
            const Spacer(),
            FilledButton.icon(onPressed: _loading ? null : _checkAllFast, icon: const Icon(Icons.play_arrow, size: 18), label: const Text('فحص الكل (سريع)')),
          ])),
          Expanded(child: ListView.builder(itemCount: _displayed.length, itemBuilder: (_, i) {
            final p = _displayed[i];
            final busy = _checking == p.address;
            return Card(margin: const EdgeInsets.symmetric(horizontal: 8, vertical: 2), child: ListTile(
              contentPadding: const EdgeInsets.only(left: 12, right: 4),
              leading: Text(p.flag, style: const TextStyle(fontSize: 24)),
              title: Text('${p.country.isNotEmpty ? p.country : "غير معروف"} • ${p.address}', style: const TextStyle(fontSize: 13)),
              subtitle: Text('${p.protocol.toUpperCase()} ${p.latency > 0 ? "• ${p.latency.toStringAsFixed(0)}ms" : ""}', style: const TextStyle(fontSize: 12)),
              trailing: busy 
                ? const SizedBox(width: 24, height: 24, child: Padding(padding: EdgeInsets.all(4), child: CircularProgressIndicator(strokeWidth: 2)))
                : ElevatedButton.icon(
                    onPressed: () => _checkSingle(p),
                    style: ElevatedButton.styleFrom(
                      padding: const EdgeInsets.symmetric(horizontal: 8),
                      minimumSize: const Size(60, 32),
                      backgroundColor: Colors.teal.withOpacity(0.2),
                      foregroundColor: Colors.teal,
                      elevation: 0,
                    ),
                    icon: const Icon(Icons.network_check, size: 16),
                    label: const Text('فحص', style: TextStyle(fontSize: 12)),
                  ),
              onTap: () => _copy(p.address),
            ));
          })),
          Container(padding: const EdgeInsets.symmetric(vertical: 8), child: Row(mainAxisAlignment: MainAxisAlignment.center, children: [
            IconButton(icon: const Icon(Icons.chevron_left), onPressed: _currentPage > 1 ? () { setState(() => _currentPage--); _apply(); } : null),
            Text('$_currentPage / $_totalPages'),
            IconButton(icon: const Icon(Icons.chevron_right), onPressed: _currentPage < _totalPages ? () { setState(() => _currentPage++); _apply(); } : null),
            const SizedBox(width: 16),
            ElevatedButton(onPressed: _showPageDialog, child: const Text('تغيير الصفحة')),
          ])),
        ]),
      ),
    );
  }

  void _showPageDialog() {
    final controller = TextEditingController(text: '$_currentPage');
    showDialog(context: context, builder: (ctx) => AlertDialog(
      title: const Text('انتقل إلى صفحة'),
      content: TextField(controller: controller, keyboardType: TextInputType.number),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('إلغاء')),
        FilledButton(onPressed: () { final v = int.tryParse(controller.text); if (v != null && v >= 1 && v <= _totalPages) { setState(() => _currentPage = v); _apply(); } Navigator.pop(ctx); }, child: const Text('انتقال')),
      ],
    ));
  }
}

class WorkingPage extends StatelessWidget {
  final List<ProxyItem> working;
  final void Function(String) onCopy;
  final Future<bool> Function(ProxyItem, String) onTest;
  final ProxyNotifier notifier;
  final String testUrl;
  const WorkingPage({super.key, required this.working, required this.onCopy, required this.onTest, required this.notifier, required this.testUrl});
  @override
  Widget build(BuildContext context) {
    return Scaffold(appBar: AppBar(title: Text('الشغالة (${working.length})')), body: ListView.builder(itemCount: working.length, itemBuilder: (_, i) {
      final p = working[i];
      return Card(margin: const EdgeInsets.symmetric(horizontal: 8, vertical: 2), child: ListTile(
        leading: Text(p.flag, style: const TextStyle(fontSize: 24)),
        title: Text('${p.country.isNotEmpty ? p.country : "غير معروف"} • ${p.address}'),
        subtitle: Text('${p.latency.toStringAsFixed(0)}ms'),
        trailing: IconButton(icon: const Icon(Icons.refresh), onPressed: () async {
          final ok = await onTest(p, testUrl);
          if (context.mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(ok ? 'شغال ✅ ${p.latency.toStringAsFixed(0)}ms' : 'غير شغال ❌')));
        }),
        onTap: () => onCopy(p.address),
      ));
    }));
  }
}

class CustomTestPage extends StatefulWidget {
  @override
  _CustomTestPageState createState() => _CustomTestPageState();
}

class _CustomTestPageState extends State<CustomTestPage> {
  final _proxyCtrl = TextEditingController();
  final _urlCtrl = TextEditingController(text: 'https://me-portal.qureo.education/login');
  String _result = '';
  bool _testing = false;

  Future<void> _test() async {
    if (!await hasInternet()) {
      setState(() => _result = '❌ لا يوجد اتصال بالإنترنت حالياً.');
      return;
    }
    setState(() { _testing = true; _result = 'جاري الفحص...'; });
    final sw = Stopwatch()..start();
    try {
      final client = HttpClient();
      client.findProxy = (_) => 'PROXY ${_proxyCtrl.text}';
      client.connectionTimeout = const Duration(seconds: 10);
      final req = await client.getUrl(Uri.parse(_urlCtrl.text));
      final resp = await req.close().timeout(const Duration(seconds: 10));
      final body = await resp.transform(utf8.decoder).join();
      sw.stop();
      setState(() {
        _result = 'الوقت: ${sw.elapsedMilliseconds}ms\nالحالة: ${resp.statusCode}\n\nالرد:\n$body';
      });
    } catch (e) {
      setState(() => _result = 'خطأ: $e');
    }
    setState(() => _testing = false);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('اختبار مخصص')),
      body: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(children: [
          TextField(controller: _proxyCtrl, decoration: const InputDecoration(labelText: 'IP:Port', border: OutlineInputBorder())),
          const SizedBox(height: 12),
          TextField(controller: _urlCtrl, decoration: const InputDecoration(labelText: 'الرابط', border: OutlineInputBorder())),
          const SizedBox(height: 12),
          FilledButton(onPressed: _testing ? null : _test, child: Text(_testing ? 'جاري الفحص...' : 'اختبر الآن')),
          const SizedBox(height: 16),
          Expanded(child: SingleChildScrollView(child: SelectableText(_result))),
        ],),
      ),
    );
  }
}
