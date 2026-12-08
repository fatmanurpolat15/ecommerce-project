package com.fatmanur.ecommerce.cart.service;

import com.fatmanur.ecommerce.auth.exception.UserNotFoundException;
import com.fatmanur.ecommerce.cart.dto.AddToCartRequest;
import com.fatmanur.ecommerce.cart.dto.CartItem;
import com.fatmanur.ecommerce.cart.dto.CartResponse;
import com.fatmanur.ecommerce.cart.exception.CartQuantityLimitException;
import com.fatmanur.ecommerce.product.entity.Product;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.repository.ProductRepository;
import com.fatmanur.ecommerce.stock.entity.Inventory;
import com.fatmanur.ecommerce.stock.exception.InsufficientStockException;
import com.fatmanur.ecommerce.stock.repository.InventoryRepository;
import com.fatmanur.ecommerce.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CartService {

    private final RedisTemplate<String, CartItem> redisTemplate;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final UserRepository userRepository;

    private static final String CART_PREFIX = "cart:";
    private static final Duration CART_TTL = Duration.ofDays(7);
    private static final int MAX_ITEM_QUANTITY = 10;
    private static final int PRICE_SCALE = 2;
    private static final RoundingMode PRICE_ROUNDING = RoundingMode.HALF_UP;

    public CartResponse getCart(String userEmail) {
        return getCart(resolveUserId(userEmail));
    }

    public CartResponse getCart(Long userId) {
        String key = CART_PREFIX + userId;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(key);
        Map<Long, CartItem> items = new LinkedHashMap<>();
        BigDecimal totalPrice = BigDecimal.ZERO.setScale(PRICE_SCALE, PRICE_ROUNDING);

        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            CartItem cartItem = toCartItem(entry.getValue());
            if (cartItem != null) {
                Product product = productRepository.findByIdAndDeletedFalse(cartItem.productId())
                        .orElse(null);

                if (product != null && product.isActive()) {
                    BigDecimal unitPrice = product.getPrice().setScale(PRICE_SCALE, PRICE_ROUNDING);
                    CartItem displayItem = new CartItem(
                            cartItem.productId(),
                            product.getName(),
                            unitPrice,
                            cartItem.quantity()
                    );
                    items.put(cartItem.productId(), displayItem);
                    BigDecimal lineTotal = unitPrice
                            .multiply(BigDecimal.valueOf(cartItem.quantity()))
                            .setScale(PRICE_SCALE, PRICE_ROUNDING);
                    totalPrice = totalPrice.add(lineTotal).setScale(PRICE_SCALE, PRICE_ROUNDING);
                } else {
                    redisTemplate.opsForHash().delete(key, cartItem.productId().toString());
                }
            }
        }

        redisTemplate.expire(key, CART_TTL);
        return new CartResponse(items, totalPrice);
    }

    public void addItem(String userEmail, AddToCartRequest request) {
        addItem(resolveUserId(userEmail), request);
    }

    public void addItem(Long userId, AddToCartRequest request) {
        Product product = productRepository.findByIdAndDeletedFalse(request.productId())
                .filter(Product::isActive)
                .orElseThrow(() -> new ProductNotFoundException("Product not found"));

        Inventory inventory = inventoryRepository.findByProductId(request.productId())
                .filter(inv -> inv.getAvailableQuantity() > 0)
                .orElseThrow(() -> new InsufficientStockException("Product is out of stock"));

        String key = CART_PREFIX + userId;
        CartItem existingItem = toCartItem(redisTemplate.opsForHash().get(key, request.productId().toString()));
        int existingQuantity = existingItem != null ? existingItem.quantity() : 0;
        int newQuantity = existingQuantity + request.quantity();

        if (newQuantity > MAX_ITEM_QUANTITY) {
            throw new CartQuantityLimitException("Maximum 10 items per product allowed in cart");
        }

        if (newQuantity > inventory.getAvailableQuantity()) {
            throw new InsufficientStockException("Insufficient stock for requested quantity");
        }

        CartItem authoritativeItem = new CartItem(
                product.getId(),
                product.getName(),
                product.getPrice().setScale(PRICE_SCALE, PRICE_ROUNDING),
                newQuantity
        );

        redisTemplate.opsForHash().put(key, product.getId().toString(), authoritativeItem);
        redisTemplate.expire(key, CART_TTL);
    }

    public void updateQuantity(String userEmail, Long productId, int quantity) {
        updateQuantity(resolveUserId(userEmail), productId, quantity);
    }

    public void updateQuantity(Long userId, Long productId, int quantity) {
        if (quantity < 1 || quantity > MAX_ITEM_QUANTITY) {
            throw new CartQuantityLimitException("Quantity must be between 1 and " + MAX_ITEM_QUANTITY);
        }

        Product product = productRepository.findByIdAndDeletedFalse(productId)
                .filter(Product::isActive)
                .orElseThrow(() -> new ProductNotFoundException("Product not found"));

        Inventory inventory = inventoryRepository.findByProductId(productId)
                .filter(inv -> inv.getAvailableQuantity() > 0)
                .orElseThrow(() -> new InsufficientStockException("Product is out of stock"));

        if (quantity > inventory.getAvailableQuantity()) {
            throw new InsufficientStockException("Insufficient stock for requested quantity");
        }

        String key = CART_PREFIX + userId;
        CartItem item = toCartItem(redisTemplate.opsForHash().get(key, productId.toString()));
        if (item != null) {
            CartItem updated = new CartItem(
                    product.getId(),
                    product.getName(),
                    product.getPrice().setScale(PRICE_SCALE, PRICE_ROUNDING),
                    quantity
            );
            redisTemplate.opsForHash().put(key, product.getId().toString(), updated);
            redisTemplate.expire(key, CART_TTL);
        }
    }

    public void removeItem(String userEmail, Long productId) {
        removeItem(resolveUserId(userEmail), productId);
    }

    public void removeItem(Long userId, Long productId) {
        String key = CART_PREFIX + userId;
        redisTemplate.opsForHash().delete(key, productId.toString());
        redisTemplate.expire(key, CART_TTL);
    }

    public void clearCart(Long userId) {
        redisTemplate.delete(CART_PREFIX + userId);
    }

    private Long resolveUserId(String email) {
        return userRepository.findByEmailAndDeletedFalse(email)
                .orElseThrow(() -> new UserNotFoundException("User not found"))
                .getId();
    }

    private CartItem toCartItem(Object raw) {
        if (raw instanceof CartItem cartItem) {
            return cartItem;
        }
        if (raw instanceof Map<?, ?> map) {
            Object productIdObj = map.get("productId");
            Object nameObj = map.get("name");
            Object priceObj = map.get("price");
            Object quantityObj = map.get("quantity");
            if (productIdObj instanceof Number productIdNum
                    && nameObj instanceof String name
                    && priceObj != null
                    && quantityObj instanceof Number quantityNum) {
                BigDecimal price = priceObj instanceof BigDecimal bd
                        ? bd.setScale(PRICE_SCALE, PRICE_ROUNDING)
                        : new BigDecimal(priceObj.toString()).setScale(PRICE_SCALE, PRICE_ROUNDING);
                return new CartItem(productIdNum.longValue(), name, price, quantityNum.intValue());
            }
        }
        return null;
    }
}
