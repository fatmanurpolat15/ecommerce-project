# React Client - Phase Plan

## Tech Stack
React 18 + TypeScript + Vite + Tailwind CSS + Axios + React Router v6 + Context API

---

## Phase 1: Project Setup + Auth

### 1.1 Project Setup
- Create new React TypeScript project with Vite
- Install and configure Tailwind CSS
- Create Axios instance (baseURL + JWT interceptor)
- Set up React Router
- Create project folder structure (pages/, components/, api/, context/, types/)

### 1.2 AuthContext
- Token state management (read/write from localStorage)
- Login function (API call → receive token → save)
- Logout function (delete token → clear state)
- isAdmin computed value (role check)
- Auto logout on 401 error

### 1.3 Login Page
- Email + password form design
- Form validation (required fields, email format)
- API call + loading state (spinner)
- Error handling (wrong password → "Invalid email or password" message)
- Successful login → redirect to /products
- If already logged in → redirect directly to /products

### 1.4 Register Page
- Email + password + name form design
- Form validation
- API call + loading state
- Error handling (email already exists → "This email is already registered" message)
- Successful registration → redirect to login page

### 1.5 ProtectedRoute Component
- Role check (for ADMIN-only pages)
- No token → redirect to /login
- No permission → redirect to /products + "Access denied" message

### 1.6 Navbar Component
- Logo + app name
- Menu items based on user role
  - USER: Products, Cart, My Orders
  - ADMIN: Products, Categories, Stock, Payments, Users
- Logout button

### 1.7 API Endpoints
| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/auth/login` | User login |
| POST | `/auth/register` | User registration |
| GET | `/auth/me` | Get current user info |

---

## Phase 2: Products (User)

### 2.1 Product List Page
- Grid view product cards (image, name, price, category)
- Pagination
- Loading state (skeleton loader)
- Empty state ("No products found")

### 2.2 Product Search
- Search bar in header
- Real-time search (with 300ms debounce)
- Search results list
- Empty results state

### 2.3 Price Range Filter
- Min/max price inputs
- Filter button
- Reflect as query params in URL (/products?min=100&max=500)
- Clear filter

### 2.4 Category Filter
- Category list on left sidebar
- Click category → filter products
- Active category highlighting
- Multi-select support

### 2.5 Product Detail Page
- Product info (name, description, price, category, stock status)
- Add to cart button (disabled if out of stock)
- Quantity selector (1-10)
- Back button

### 2.6 API Endpoints
| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/products` | Product list (?search, ?min, ?max, ?categoryId) |
| GET | `/products/{id}` | Single product detail |
| GET | `/products/search` | Search products |
| GET | `/products/price` | Price range filter |
| GET | `/products/category/{categoryId}` | Filter by category |

---

## Phase 3: Cart + Address + Order

### 3.1 Cart Page
- Product list (image, name, unit price, quantity, total)
- Quantity update (+/- buttons)
- Remove item (X button + confirmation dialog)
- Subtotal and total calculation
- Empty cart state ("Your cart is empty" + start shopping button)
- Place order button

### 3.2 Address Management Page
- Address list
- Add new address form (title, city, district, street)
- Set default address (star icon)
- Delete address (confirmation dialog)
- Warning when trying to delete default address

### 3.3 Checkout Page
- Order summary (products, total price)
- Address selection (default address auto-selected)
- Order confirmation
- Loading state
- Successful order → redirect to order detail page
- Error handling (out of stock → "Product is no longer available")

### 3.4 My Orders Page
- Order list (order number, date, total, status badge)
- Status colors:
  - CREATED → gray
  - PAYMENT_PENDING → yellow
  - PAID → blue
  - FULFILLED → green
  - CANCELLED → red
  - NOT_COMPLETED → orange
- Click to view order detail

### 3.5 Order Detail Page
- Order info (number, date, total, status)
- Product list
- Payment info (transaction status, reference)
- Cancel button (active for CREATED, PAYMENT_PENDING, PAID statuses)
- Cancel confirmation dialog

### 3.6 Order Cancellation
- Click cancel button → confirmation dialog
- API call
- Successful cancel → status updated
- Error handling

### 3.7 API Endpoints
| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/cart` | View cart |
| POST | `/cart/items` | Add item to cart |
| PUT | `/cart/items/{productId}` | Update quantity in cart |
| DELETE | `/cart/items/{productId}` | Remove item from cart |
| GET | `/addresses` | Address list |
| GET | `/addresses/{addressId}` | Single address detail |
| POST | `/addresses` | Add address |
| DELETE | `/addresses/{addressId}` | Delete address |
| PUT | `/addresses/{addressId}/default` | Set default address |
| POST | `/orders/checkout` | Place order |
| GET | `/orders` | My orders |
| GET | `/orders/{orderId}` | Order detail |
| PATCH | `/orders/{orderId}/cancel` | Cancel order |

---

## Phase 4: Admin - Product + Category + Stock

### 4.1 Admin Product Management
- Product list table (name, price, category, active/inactive, actions)
- Add new product form
- Edit product form
- Delete product (confirmation dialog)
- Active/Inactive toggle
- Error handling

### 4.2 Admin Category Management
- Category list table
- Add new category form
- Edit category form
- Delete category (confirmation dialog)
- Warning when deleting category with linked products

### 4.3 Admin Stock Management
- Stock list table (product name, available stock, reserved)
- Stock update form
- Warning when stock drops to 0
- Optimistic locking error (concurrent update) → "Stock was updated, please try again"

### 4.4 API Endpoints
| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/products` | Add product |
| PUT | `/products/{id}` | Edit product |
| DELETE | `/products/{id}` | Delete product |
| PATCH | `/products/{id}/active` | Toggle Active/Inactive |
| GET | `/categories` | Category list |
| GET | `/categories/{id}` | Single category detail |
| POST | `/categories` | Add category |
| PUT | `/categories/{id}` | Edit category |
| DELETE | `/categories/{id}` | Delete category |
| GET | `/stocks/{productId}` | View stock |
| PUT | `/stocks/{productId}` | Update stock |

---

## Phase 5: Admin - Payment + User + Order Management + Dashboard

### 5.1 Admin Payment Management
- All payments table (order number, amount, status, reference, date)
- Status colors (SUCCEEDED → green, FAILED → red, CREATED → gray)
- Click order number → payments for that order
- Search by order number

### 5.2 Admin Order Management
- All orders table
- Order status update (dropdown: PAID → FULFILLED)
- Status update confirmation dialog
- Invalid status transition error

### 5.3 Admin User Management
- User list table
- Delete user (confirmation dialog)
- Admin cannot delete themselves
- Error handling

### 5.4 Admin Dashboard
- Total order count
- Total revenue
- Today's orders
- Recent payments (last 10)
- Stock alerts (products with stock below 5)

### 5.5 API Endpoints
| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/admin/payments` | All payments |
| GET | `/admin/orders/{orderId}/payments` | Payments for an order |
| PATCH | `/orders/{orderId}/status` | Admin update order status |
| DELETE | `/auth/{id}` | Delete user |
| GET | `/auth/admin/dashboard` | Admin dashboard |

---

## Common

### Error Handling
- 401 → Auto logout + redirect to /login
- 403 → "You don't have permission" message
- 404 → "Resource not found" message
- 500 → "Server error, please try again" message
