# React Client - Phase Plan

## Tech Stack
React 18 + TypeScript + Vite + Tailwind CSS + Axios + React Router v6 + Context API

---

## Phase 1: Proje Kurulumu + Auth

### 1.1 Proje Kurulumu
- Vite ile yeni React TypeScript projesi oluştur
- Tailwind CSS kurulumu ve yapılandırması
- Axios instance oluştur (baseURL + JWT interceptor)
- React Router kurulumu
- Proje klasör yapısını oluştur (pages/, components/, api/, context/, types/)

### 1.2 AuthContext
- Token state yönetimi (localStorage'dan oku/yaz)
- Login fonksiyonu (API çağrısı → token al → kaydet)
- Logout fonksiyonu (token'ı sil → state temizle)
- isAdmin computed value (role kontrolü)
- 401 hatası alındığında otomatik logout

### 1.3 Login Sayfası
- Email + password formu tasarla
- Form validasyonu (boş bırakılamaz, email formatı)
- API bağlantısı + yükleme durumu (spinner)
- Hata yönetimi (yanlış şifre → "Email veya şifre hatalı" toast)
- Başarılı login → /products sayfasına redirect
- Zaten giriş yapılmışsa direkt /products'a redirect

### 1.4 Register Sayfası
- Email + password + isim formu tasarla
- Form validasyonu
- API bağlantısı + yükleme durumu
- Hata yönetimi (email zaten var → "Bu email zaten kayıtlı" toast)
- Başarılı kayıt → login sayfasına redirect

### 1.5 ProtectedRoute Bileşeni
- Rol kontrolü (ADMIN-only sayfalar için)
- Token yoksa /login'a redirect
- Yetki yoksa /products'a redirect + "Bu sayfaya erişim yetkiniz yok" toast

### 1.6 Navbar Bileşeni
- Logo + sayfa ismi
- Kullanıcı rolüne göre menü öğeleri
  - USER: Ürünler, Sepet, Siparişlerim
  - ADMIN: Ürünler, Kategoriler, Stok, Ödemeler, Kullanıcılar
- Logout butonu
- Mobil hamburger menü

### 1.7 API Endpoint'ler
| Method | Endpoint | Açıklama |
|--------|----------|----------|
| POST | `/auth/login` | Kullanıcı girişi |
| POST | `/auth/register` | Kullanıcı kaydı |
| GET | `/auth/me` | Mevcut kullanıcı bilgisi |

---

## Phase 2: Ürünler (User)

### 2.1 Ürün Listesi Sayfası
- Grid görünümde ürün kartları (fotoğraf, isim, fiyat, kategori)
- Sayfalama (pagination)
- Yükleme durumu (skeleton loader)
- Boş liste durumu ("Ürün bulunamadı")

### 2.2 Ürün Arama
- Header'da arama kutusu
- Gerçek zamanlı arama (debounce ile, 300ms gecikme)
- Arama sonuçları listesi
- Boş sonuç durumu

### 2.3 Fiyat Aralığı Filtresi
- Minimum/maksimum fiyat inputları
- Filtrele butonu
- URL'e query param olarak yansıtma (/products?min=100&max=500)
- Filtre temizleme

### 2.4 Kategori Filtresi
- Sol tarafta kategori listesi
- Kategoriye tıkla → filtrele
- Aktif kategori vurgulama
- Çoklu seçim desteği

### 2.5 Ürün Detayı Sayfası
- Ürün bilgileri (isim, açıklama, fiyat, kategori, stok durumu)
- Sepete ekle butonu (stok 0 ise pasif)
- Miktar seçimi (1-10 arası)
- Geri butonu

### 2.6 API Endpoint'ler
| Method | Endpoint | Açıklama |
|--------|----------|----------|
| GET | `/products` | Ürün listesi (?search, ?min, ?max, ?categoryId) |
| GET | `/products/{id}` | Tek ürün detayı |
| GET | `/products/search` | Ürün arama |
| GET | `/products/price` | Fiyat aralığı filtresi |
| GET | `/products/category/{categoryId}` | Kategoriye göre filtreleme |

---

## Phase 3: Sepet + Adres + Sipariş

### 3.1 Sepet Sayfası
- Ürün listesi (fotoğraf, isim, birim fiyat, miktar, toplam)
- Miktar güncelleme (+/- butonları)
- Ürün silme (çarpı butonu + onay dialogu)
- Ara toplam ve genel toplam hesaplama
- Boş sepet durumu ("Sepetiniz boş" mesajı + alışverişe başla butonu)
- Sipariş ver butonu

### 3.2 Adres Yönetimi Sayfası
- Adres listesi
- Yeni adres ekleme formu (başlık, il, ilçe, sokak)
- Varsayılan adres belirleme (yıldız ikonu)
- Adres silme (onay dialogu)
- Varsayılan adres silinmeye çalışılırsa uyarı

### 3.3 Checkout Sayfası
- Sipariş özeti (ürünler, toplam fiyat)
- Adres seçimi (varsayılan adres otomatik seçili)
- Sipariş onayı
- Yükleme durumu
- Başarılı sipariş → sipariş detay sayfasına redirect
- Hata yönetimi (stok tükendi → "Ürün stokta kalmadı" hatası)

### 3.4 Siparişlerim Sayfası
- Sipariş listesi (sipariş numarası, tarih, toplam, status badge)
- Status renkleri:
  - CREATED → gri
  - PAYMENT_PENDING → sarı
  - PAID → mavi
  - FULFILLED → yeşil
  - CANCELLED → kırmızı
  - NOT_COMPLETED → turuncu
- Sipariş detayına tıkla

### 3.5 Sipariş Detayı Sayfası
- Sipariş bilgileri (numara, tarih, toplam, status)
- Ürün listesi
- Ödeme bilgileri (transaction status, referans)
- İptal butonu (CREATED, PAYMENT_PENDING, PAID durumlarında aktif)
- İptal onay dialogu

### 3.6 Sipariş İptal
- İptal butonuna tıkla → onay dialogu
- API çağrısı
- Başarılı iptal → status güncellenir
- Hata yönetimi

### 3.7 API Endpoint'ler
| Method | Endpoint | Açıklama |
|--------|----------|----------|
| GET | `/cart` | Sepeti görüntüle |
| POST | `/cart/items` | Sepete ürün ekle |
| PUT | `/cart/items/{productId}` | Sepette miktar güncelle |
| DELETE | `/cart/items/{productId}` | Sepetten ürün sil |
| GET | `/addresses` | Adres listesi |
| GET | `/addresses/{addressId}` | Tek adres detayı |
| POST | `/addresses` | Adres ekle |
| DELETE | `/addresses/{addressId}` | Adres sil |
| PUT | `/addresses/{addressId}/default` | Varsayılan adres belirle |
| POST | `/orders/checkout` | Sipariş ver |
| GET | `/orders` | Siparişlerim |
| GET | `/orders/{orderId}` | Sipariş detayı |
| PATCH | `/orders/{orderId}/cancel` | Sipariş iptal |

---

## Phase 4: Admin - Ürün + Kategori + Stok

### 4.1 Admin Ürün Yönetimi
- Ürün listesi tablosu (isim, fiyat, kategori, aktif/pasif, işlemler)
- Yeni ürün ekleme formu
- Ürün düzenleme formu
- Ürün silme (onay dialogu)
- Aktif/Pasif toggle
- Hata yönetimi

### 4.2 Admin Kategori Yönetimi
- Kategori listesi tablosu
- Yeni kategori ekleme formu
- Kategori düzenleme formu
- Kategori silme (onay dialogu)
- Kategori silinirken bağlı ürünler varsa uyarı

### 4.3 Admin Stok Yönetimi
- Stok listesi tablosu (ürün adı, mevcut stok, reserved)
- Stok güncelleme formu
- Stok 0'a düşerse uyarı
- Optimistic locking hatası (eş zamanlı güncelleme) → "Stok güncellendi, lütfen tekrar deneyin"

### 4.4 API Endpoint'ler
| Method | Endpoint | Açıklama |
|--------|----------|----------|
| POST | `/products` | Ürün ekle |
| PUT | `/products/{id}` | Ürün düzenle |
| DELETE | `/products/{id}` | Ürün sil |
| PATCH | `/products/{id}/active` | Aktif/Pasif toggle |
| GET | `/categories` | Kategori listesi |
| GET | `/categories/{id}` | Tek kategori detayı |
| POST | `/categories` | Kategori ekle |
| PUT | `/categories/{id}` | Kategori düzenle |
| DELETE | `/categories/{id}` | Kategori sil |
| GET | `/stocks/{productId}` | Stok görüntüleme |
| PUT | `/stocks/{productId}` | Stok güncelleme |

---

## Phase 5: Admin - Ödeme + Kullanıcı + Sipariş Yönetimi + Dashboard

### 5.1 Admin Ödeme Yönetimi
- Tüm ödemeler tablosu (sipariş no, tutar, status, referans, tarih)
- Status renkleri (SUCCEEDED → yeşil, FAILED → kırmızı, CREATED → gri)
- Sipariş numarasına tıkla → o siparişin ödemeleri
- Arama (sipariş numarasına göre)

### 5.2 Admin Sipariş Yönetimi
- Tüm siparişler tablosu
- Sipariş status güncelleme (dropdown: PAID → FULFILLED)
- Status güncelleme onay dialogu
- Geçersiz status geçişi hatası

### 5.3 Admin Kullanıcı Yönetimi
- Kullanıcı listesi tablosu
- Kullanıcı silme (onay dialogu)
- Admin kendi kendini silemez
- Hata yönetimi

### 5.4 Admin Dashboard
- Toplam sipariş sayısı
- Toplam gelir
- Bugünkü siparişler
- Son ödemeler (son 10)
- Stok uyarıları (stok 5'in altındaki ürünler)

### 5.5 API Endpoint'ler
| Method | Endpoint | Açıklama |
|--------|----------|----------|
| GET | `/admin/payments` | Tüm ödemeler |
| GET | `/admin/orders/{orderId}/payments` | Siparişin ödemeleri |
| PATCH | `/orders/{orderId}/status` | Admin sipariş status güncelleme |
| DELETE | `/auth/{id}` | Kullanıcı silme |
| GET | `/auth/admin/dashboard` | Admin dashboard |

---

## Ortak Konular

### Hata Yönetimi
- 401 → Otomatik logout + /login'a redirect
- 403 → Yetkiniz yok mesajı
- 404 → Kaynak bulunamadı mesajı
- 500 → Sunucu hatası mesajı
