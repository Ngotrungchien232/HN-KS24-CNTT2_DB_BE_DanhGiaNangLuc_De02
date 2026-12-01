package vn.rikkei.cinemabox.customer;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.BadRequestException;
import vn.rikkei.cinemabox.common.DuplicateResourceException;
import vn.rikkei.cinemabox.common.PageResponse;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;

@Service
@Transactional(readOnly = true)
public class CustomerService {

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    @Transactional
    public CustomerResponse create(CreateCustomerRequest req) {
        if (customerRepository.existsByEmail(req.email())) {
            throw new DuplicateResourceException("Email đã tồn tại: " + req.email());
        }

        Customer customer = new Customer();
        customer.setFullName(req.fullName());
        customer.setEmail(req.email());
        customer.setPhone(req.phone());
        customer.setMemberLevel(req.memberLevel() == null ? "STANDARD" : req.memberLevel());

        try {
            Customer saved = customerRepository.saveAndFlush(customer);
            return CustomerResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Email đã tồn tại: " + req.email());
        }
    }

    public CustomerResponse getById(Long id) {
        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + id));
        return CustomerResponse.from(customer);
    }

    public PageResponse<CustomerResponse> list(int page, int size) {
        if (page < 0) {
            throw new BadRequestException("Tham số page không được âm");
        }
        if (size < 1 || size > 20) {
            throw new BadRequestException("Tham số size phải từ 1 đến 20");
        }

        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<CustomerResponse> dtoPage = customerRepository
                .findAll(PageRequest.of(page, size, sort))
                .map(CustomerResponse::from);
        return PageResponse.from(dtoPage);
    }
}
