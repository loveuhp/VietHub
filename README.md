# VietHub by HuyArs 1.159 – Hộp thư thông báo hợp nhất (kiểu BlackBerry Hub)

Mở bằng Android Studio (Koala trở lên, JDK 17) -> Sync -> Run, hoặc đẩy lên GitHub để Actions tự build APK.

- Gom mọi thông báo (Zalo, Messenger, Telegram, SMS, email...) vào một danh sách duy nhất, lưu trên máy, không gửi đi đâu (trừ Tóm tắt bằng AI: mặc định tắt, chỉ gửi nội dung bạn bấm Tóm tắt khi đã tự bật và nhập khoá API).
- Tìm Mail cho kết quả hai mục: "Thư" và "Tệp đính kèm" (tìm theo tên tệp và chữ bên trong Excel, PowerPoint, Word, PDF, văn bản): gõ tên khách hay mã xe là ra đúng tệp, chạm để xem trước, giữ để gửi Zalo / Messenger.
- Chia sẻ nhanh tệp đính kèm: giữ tệp, chọn Gửi qua Zalo / Messenger / Chia sẻ…
- Chỉ gom các ứng dụng cơ bản: Cuộc gọi, Tin nhắn, Facebook, TikTok, Zalo, Messenger, Telegram và các ứng dụng email (tạm thời chưa cho bật thêm ứng dụng khác).
- Cập nhật OTA ngay trong app (Cài đặt > Cập nhật), lấy bản mới từ GitHub Releases của loveuhp/VietHub.
- Gom theo ứng dụng: tên ứng dụng nổi bật, thông báo bên dưới, mới nhất ở trên cùng; đọc toàn bộ nội dung và trả lời nhanh.
- Gom theo đối tượng: mỗi người / nhóm một dòng, mở ra xem cả cuộc trò chuyện kèm tin bạn đã trả lời.
- Trả lời mọi ứng dụng (gửi thẳng hoặc “Chép & mở” cuộc trò chuyện) và hiện số tin chưa đọc trên biểu tượng.
- Đồng bộ đã đọc theo thời gian thực (đọc ở laptop / ứng dụng chính chủ thì VietHub tự đã đọc), hiện ảnh bài đăng và ảnh tin nhắn, trả lời Facebook trực tiếp (qua nút trả lời hoặc Trợ năng).
- Ghim ứng dụng để nhóm luôn nằm trên cùng.
- Thanh tab nổi ở đáy: Tất cả, Chưa đọc, Ghim, Ứng dụng (vuốt trái phải để đổi tab). Tìm kiếm không phân biệt dấu tiếng Việt.
- Trả lời nhanh ngay trong VietHub cho các ứng dụng có nút "Trả lời" trên thông báo (dùng RemoteInput).
- Chạm để đọc, giữ để ghim / xoá một ứng dụng. Gạt thông báo gốc = đánh dấu đã đọc (tắt được).
- Giao diện kiểu iOS, sáng / tối / tự động. Sao lưu và khôi phục bằng file zip.
- Chỉ Android: iOS không cho ứng dụng đọc thông báo của ứng dụng khác.

Lần đầu: mở VietHub -> chạm khung cam -> bật "VietHub" trong "Truy cập thông báo". Nếu Android 13+ chặn
(cài ngoài CH Play): Cài đặt > Ứng dụng > VietHub > ⋮ > Cho phép cài đặt bị hạn chế.

## Mới trong 1.159
- Tin chưa đọc ở mọi tab: tên in đậm, giờ màu xanh đậm, chấm xanh ở góc trên phải avatar hoặc biểu tượng (thay chấm ở cột bên trái). Tab Ứng dụng: ứng dụng có tin chưa đọc in đậm tên và có chấm trên biểu tượng.
- Nội dung danh sách được đẩy sát lề trái hơn, thẳng hàng với biểu tượng ở tiêu đề nhóm.

## Mới trong 1.158
- Đọc trong VietHub (mở cuộc trò chuyện hoặc đánh dấu đã đọc) thì thông báo gốc của ứng dụng trên thanh thông báo cũng mất. Tắt được ở Cài đặt > Tin nhắn. Chiều ngược lại (gạt hoặc đọc ở ứng dụng gốc thì VietHub đánh dấu đã đọc) giữ nguyên.

## Mới trong 1.157
- Menu giữ tệp đính kèm (trong thư và trong kết quả tìm Mail), menu chạm địa chỉ email và nút Gửi ở khung xem trước: cùng kiểu bo góc, có biểu tượng như các menu khác.

## Mới trong 1.156
- Giữ vào tên ứng dụng: menu mới bo góc, có biểu tượng, hiện ngay cạnh tên ứng dụng, giống menu nhấn giữ cuộc trò chuyện.

## Mới trong 1.155
- Chạm vào ô tìm kiếm (Tìm thông báo / Tìm kiếm Mail): thanh Tab và hai nút nổi Chưa đọc / New Mail mờ dần rồi ẩn, danh sách kết quả kéo dài xuống sát bàn phím.
- Đóng bàn phím (nút Xong, Back hoặc mũi tên xuống) thì thanh Tab và hai nút hiện dần trở lại, chữ đang tìm vẫn giữ nguyên.

## Mới trong 1.154
- Ô tìm kiếm ở tab Mail cho kết quả hai mục tách riêng: "Thư" (như trước) và "Tệp đính kèm". Thư không còn bị lẫn vào kết quả chỉ vì tệp bên trong khớp.
- Mục "Tệp đính kèm": mỗi tệp một dòng gồm biểu tượng đúng loại tệp, tên tệp, đoạn chữ quanh chỗ khớp (không dấu) và thư chứa tệp. Chạm để xem trước ngay; giữ để Xem trước, Gửi qua Zalo, Gửi qua Messenger, Chia sẻ…, Mở bằng ứng dụng khác hoặc Mở thư chứa tệp. Hiện 5 tệp đầu, còn lại bấm Xem thêm.
- Tìm được cả theo tên tệp (gõ "bang gia" ra bang-gia.xlsx), không chỉ chữ bên trong.
- Chỉ mục chuyển sang lưu theo từng tệp và lập thêm cho PDF (đọc chữ trong PDF ở mức cố gắng: PDF scan chỉ có ảnh, PDF đặt mật khẩu hoặc dùng phông lạ thì không ra chữ). Lần đầu mở bản này app tự lập lại chỉ mục ngầm một lần.

## Mới trong 1.153
- Tìm theo nội dung tệp đính kèm: ở tab Mail gõ tên khách hoặc mã xe là ra thư có tệp xlsx, pptx, docx (và xls, ppt, doc, txt, csv) chứa chữ đó. Không phân biệt hoa thường và dấu tiếng Việt. Chỉ tìm trong thư đã tải đầy đủ về máy (đã mở xem hoặc bật tự tải thư đầy đủ); chỉ mục nằm trên máy, mỗi thư tối đa 150 KB chữ. Cài đặt > Tin nhắn > "Tìm theo nội dung tệp đính kèm" để lập lại chỉ mục.
- Chia sẻ nhanh tệp đính kèm: giữ tệp trong thư, chọn "Gửi qua Zalo", "Gửi qua Messenger" hoặc "Chia sẻ…" để gửi thẳng, khỏi lưu về máy rồi mở lại. Khung xem trước tệp cũng có nút Gửi.
- Tóm tắt bằng AI (tuỳ chọn, MẶC ĐỊNH TẮT): bật trong Cài đặt > Tin nhắn > "Tóm tắt bằng AI" và nhập khoá API của bạn. Khi bấm "✦ Tóm tắt" ở màn xem thư hoặc cuộc trò chuyện, nội dung đó mới được gửi tới dịch vụ AI (api.anthropic.com); có hộp hỏi đồng ý lần đầu. Khoá mã hoá bằng Keystore, không nằm trong file sao lưu. Không bật thì VietHub vẫn không gửi gì ra ngoài.

## Mới trong 1.152
- Hộp thoại hội thoại trên điện thoại: lề 10dp như mức chung (trước là 12dp).
- Thanh Tab (màn chính và Cài đặt) cách đáy 12dp như thanh Huỷ · Gửi và Quay lại · Trả lời; mọi thanh nổi cùng một mức.
- Máy gập: thẻ đầu thư bên phải ngang hàng biểu tượng VietHub bên trái.
- Menu địa chỉ email: bo 24, đệm 8, chữ 16 như menu thư mục / nhấn giữ; cách mép màn hình 10dp.

## Mới trong 1.151
- Cài đặt và Giới thiệu: dùng chung mức lề ngang 10dp như danh sách và màn thư.
- Máy gập / màn hình rộng: đáy danh sách bên trái bằng đáy khung xem thư bên phải (cùng cách mép dưới 10dp).
- Thanh nút nổi (Tab, Huỷ · Gửi, Quay lại · Trả lời) và hai nút nổi Chưa đọc / New Mail: lề ngang 16dp thay cho 22dp, thanh rộng hơn, bớt thụt so với khung nội dung.
- Bo góc gom về 3 mức: 12 (nút, ô nhỏ), 18 (khối nội dung, bong bóng chat), 24 (khung lớn); thanh Tab giữ dạng viên thuốc, nút tròn giữ nguyên.
- Đầu thư: đệm trong thống nhất 16 / 12 / 16 / 10 ở cả soạn thư, xem thư và khung phải của máy gập.
- Khoảng cách dọc giữa các khối ở màn soạn thư và xem thư thống nhất 6dp.

## Mới trong 1.150
- Máy gập / màn hình rộng: khung xem thư bên phải cách mép phải đúng 10dp như lề trái của danh sách (trước đây bị cộng đôi lề nên rộng gấp đôi).
- Máy gập / màn hình rộng: thu hẹp khe giữa danh sách và khung xem thư (thanh kéo mảnh hơn, bỏ lề thừa bên trái khung phải).

## Mới trong 1.149
- Giao diện: đồng bộ MỘT mức lề ngang 10dp (Ui.EDGE) cho mọi khối: danh sách chính, đầu thư, thanh công cụ định dạng, hàng tệp đính kèm, khung nội dung thư; không còn sát mép như 1.147 / 1.148, cũng không xa như 12-16dp trước đó.
- Soạn thư và xem thư: khung nội dung thư cách hai mép và mép dưới 10dp (vẫn bo góc 18), thanh nút nổi đè lên trên.
- Máy gập / màn hình rộng: khung xem thư bên phải cách mép phải và mép dưới 10dp, khối bên trong khung cũng dùng cùng mức lề.

## Mới trong 1.148
- Soạn thư và xem thư: đầu thư, thanh công cụ định dạng và hàng tệp đính kèm thu lề ngang từ 12dp xuống 4dp, nội dung sát hai mép hơn (khung nội dung thư vẫn tràn sát mép).

## Mới trong 1.147
- Soạn thư và xem thư: khung nội dung tràn sát hai mép trái / phải và mép dưới (vẫn bo góc 18), thanh nút nổi đè lên trên; đầu thư và thanh công cụ giữ lề 12dp.

## Mới trong 1.146
- Soạn thư và xem thư (máy gập / máy tính bảng cũng vậy): khung nội dung cách đều 12dp ở cả 4 cạnh (trên, trái, phải, dưới); thanh nút nổi nằm lọt trong khung, cách mép khung 10dp.
- Soạn thư: sửa dứt điểm khối xám ở hai góc dưới thanh Huỷ · Gửi (bỏ lớp bọc làm cắt bóng đổ).

## Mới trong 1.145
- Xem thư: khung nội dung thư bo đủ 4 góc và tràn xuống gần hết mép dưới (cách 6dp), thanh Quay lại · Trả lời · Chuyển tiếp nổi đè lên trên; cuối thư chừa dải trống để chữ không bị che.

## Mới trong 1.144
- Soạn thư: khung soạn bo đủ 4 góc (cả hai góc dưới), đáy cách mép màn hình một chút.
- Menu nổi (nhấn giữ, thư mục, địa chỉ email): hiện / tắt mờ dần nhanh hơn (110 ms hiện, 80 ms tắt).

## Mới trong 1.143
- Soạn thư: nút "Thư chuyển tiếp" / "Trích thư gốc" đưa lên đầu thanh công cụ (xanh đặc = bật, xám = tắt); bỏ hàng riêng bên dưới.
- Soạn thư: sửa lỗi hiện khối xám vuông ở hai góc dưới của thanh Huỷ · Gửi nổi (bóng đổ bị cắt).
- Menu nhấn giữ, menu thư mục và menu địa chỉ email hiện / tắt bằng hiệu ứng mờ dần.

## Mới trong 1.142
- Soạn thư: khung soạn bo góc 18 đồng bộ với thẻ đầu thư và hàng Trích thư gốc / Thư chuyển tiếp; khung tràn xuống hết mép dưới, thanh Huỷ · Gửi nổi đè lên trên.
- Soạn thư: thanh công cụ định dạng gom thành MỘT hàng, vuốt ngang để xem hết nút, nhường chỗ cho khung soạn.
- Gửi thư: thanh tiến độ thế chỗ thanh Huỷ · Gửi, hiện từng bước (đóng gói, kết nối, đăng nhập, gửi theo số byte đã đi) kèm phần trăm; đầy 100% rồi mới đóng màn soạn, lỗi thì trở lại như cũ.

## Mới trong 1.141
- Soạn Trả lời / Chuyển tiếp: nút bật/tắt "Thư chuyển tiếp" / "Trích thư gốc" nằm ở hàng riêng ngay trên khung soạn, luôn thấy đủ (trước đây bị tràn khỏi hàng công cụ).
- Menu nhấn giữ thư: tự bung LÊN khi thư nằm sát đáy (gần thanh Tab) để không bị che hay cắt mất mục; đủ chỗ thì vẫn bung xuống.

## Mới trong 1.140
- Xem trước PPTX: hiện logo, dải tiêu đề của mẫu slide; PDF và hình EMF dựng nét hơn khi phóng to.

## Mới trong 1.139
- Menu nhấn giữ bo góc, có biểu tượng; thêm Trả lời và Chuyển tiếp cho thư.

## Mới trong 1.138
- Menu thư mục bo góc nổi khối có biểu tượng; thư của mọi thư mục hiện ngay trên màn hình chính như Hộp thư đến.

## Mới trong 1.137
- Exchange: chạm tiêu đề Mail để chọn Hộp thư đến, Nháp, Đang gửi, Đã gửi, Lưu trữ, Thùng rác; nhấn giữ thư để chuyển thư mục.

## Mới trong 1.136
- Xem trước PowerPoint: vẽ được hình EMF (sơ đồ, đối tượng nhúng).

## Mới trong 1.135
- Xem trước PowerPoint: hiện biểu đồ cột, thanh, đường, tròn, sơ đồ SmartArt và ảnh đại diện của đối tượng nhúng.

## Mới trong 1.134
- Xem nhanh PowerPoint (.pptx) dựng lại từng slide đúng bố cục: khung chữ đặt đúng vị trí và cỡ (kể cả chữ kế thừa từ bản cái), chữ đậm / nghiêng / màu / căn lề, hình ảnh (có cắt), bảng, hình khối có màu nền và viền, nhóm đối tượng, màu hoặc ảnh nền. Sửa lỗi tệp slide toàn hình ảnh chỉ hiện khung trống "Slide 1…12".

## Mới trong 1.133
- Sửa lỗi xem nhanh PDF báo "Document already closed".
- Xem nhanh Excel (.xlsx) giữ định dạng của tệp: độ rộng cột, chiều cao dòng, ô gộp, chữ đậm / nghiêng / gạch chân / màu / cỡ chữ, màu nền, viền, căn lề, xuống dòng trong ô, định dạng số (dấu phân cách nghìn, số thập phân, %, tiền) và ngày; chữ dài tràn sang ô trống bên phải như Excel; bỏ qua dòng / cột ẩn.

## Mới trong 1.132
- Sửa lỗi xem nhanh Excel (.xlsx) cho tệp do phần mềm khác xuất ra (thẻ XML có tiền tố riêng hoặc thiếu bảng liên kết trang tính): đọc thẻ không phụ thuộc tiền tố, tự dò các trang tính trong gói nếu danh sách trang tính hỏng; tệp không đọc được trang nào sẽ báo rõ.
- Xem nhanh PDF: chụm hai ngón để phóng to / thu nhỏ và kéo để di chuyển (dựng trang thành ảnh, hiện tiến độ "Đang dựng trang i/n", tối đa 80 trang).

## Mới trong 1.131
- Tệp đính kèm: chạm là xem trước ngay (tệp không xem trước được thì mở bằng ứng dụng ngoài); giữ lâu mới hiện menu Xem trước / Mở bằng ứng dụng khác / Lưu vào máy. Trong màn xem trước có sẵn nút Mở và Lưu ở thanh trên.
- Xem trước Word / Excel / PowerPoint đời cũ (.doc, .xls, .ppt) ngoài .docx / .xlsx / .pptx; nhận diện loại tệp theo nội dung nên tên tệp thiếu đuôi hoặc sai đuôi vẫn xem được. Excel hiện đúng số dòng thật của tệp.
- Xem trước lỗi thì hiện rõ nguyên nhân thay vì báo chung chung.

## Mới trong 1.130
- Xem trước tệp đính kèm trong ứng dụng thêm Word (.docx), Excel (.xlsx) và PowerPoint (.pptx): Word hiện chữ, tiêu đề, bảng, ảnh; Excel hiện giá trị ô theo từng trang tính (ngày hiện đúng dạng, tối đa 1500 dòng / 40 cột); PowerPoint hiện chữ và bảng từng slide. Là bản xem nhanh, không giữ đúng bố cục gốc; tệp cũ .doc / .xls / .ppt vẫn mở bằng ứng dụng ngoài.

## Mới trong 1.129
- A− / A+ đổi cỡ chữ mỗi lần 5% (80%–200%), ở cả thư và hội thoại.
- Chạm tệp đính kèm trong thư: thêm "Xem trước" ngay trong ứng dụng cho ảnh, PDF và tệp văn bản (txt, csv, json...); Word / Excel... vẫn mở bằng ứng dụng ngoài.

## Mới trong 1.128
- Máy gập, khung đọc thư bên phải: đầu thư gọn hơn (tiêu đề cỡ nhỏ tối đa 2 dòng, tên người gửi và ngày giờ chung một dòng, ảnh đại diện 34dp, đệm và dòng Tới / Cc sát hơn, các nút Dạng / Bố cục / A− / A+ thu nhỏ), nội dung thư tràn xuống mép dưới màn hình (thanh Đóng · Trả lời · Chuyển tiếp nổi đè lên, cuối thư chừa dải trống để cuộn tới hết).
- Máy gập: khung bên phải (thư và hội thoại) tràn xuống mép dưới như khung danh sách bên trái.
- Máy gập: hiện % cỡ chữ hiện tại giữa nút A− và A+ (ở cả thư và hội thoại).

## Mới trong 1.127
- Máy gập: thu hẹp khoảng cách giữa danh sách và khung phải; lề ngoài cùng của khung phải bằng lề trái của danh sách (16dp), thư và hội thoại căn lề giống nhau.

## Mới trong 1.126
- Máy gập: chỉnh cỡ chữ khung bên phải bằng nút A− / A+ (80%–200%): ở cuộc trò chuyện đặt cạnh nút ✕, ở thư đặt cạnh nút Dạng / Bố cục; cỡ chữ dùng chung và được nhớ lần sau.

## Mới trong 1.125
- Máy gập: tự đổi sang giao diện 2 khung ngay khi mở máy (và về 1 khung khi gập lại), đo bề rộng thật của cửa sổ thay vì chờ hệ thống báo; khai báo ứng dụng co giãn được và không bị ép khung tỉ lệ cũ trên màn hình gập.

## Mới trong 1.124
- Máy gập: nút cập nhật thu nhỏ ở khung danh sách (bản mới nhất chỉ còn ô tròn ✓, có bản mới thì chỉ chữ "Cập nhật"), tên VietHub không còn bị xuống dòng hay bị nút đè lên.

## Mới trong 1.123
- Sửa lỗi build bản 1.122 (trùng tên biến khi dựng thanh ngăn giữa hai khung).

## Mới trong 1.122
- Sửa lỗi build bản 1.121 (thiếu tham số khi nhúng đọc thư vào khung phải).
- Máy gập: thanh ngăn giữa hai khung kéo được sang trái / phải để chỉnh độ rộng danh sách và khung đọc (từ 340dp, chừa tối thiểu 340dp cho khung phải), tự nhớ lần sau; chạm đúp thanh ngăn để về mặc định.

## Mới trong 1.121
- Máy gập: bấm một thư trong tab Mail khi đã mở máy thì thư hiện đầy đủ ngay ở khung bên phải (đầu thư, Tới / Cc, tệp đính kèm, nội dung HTML, Trả lời, Chuyển tiếp, nút Đóng) thay vì mở màn hình riêng; dòng thư đang đọc được tô xanh nhạt. Điện thoại và màn ngoài vẫn mở màn hình đọc thư như cũ.

## Mới trong 1.120
- Máy gập: khi mở máy (màn hình từ 600dp), VietHub chia 2 khung: danh sách bên trái, cuộc trò chuyện bên phải kèm ô trả lời; dòng đang xem được tô xanh nhạt, nút ✕ để đóng, chưa chọn thì hiện lời nhắc. Gập máy lại thì về giao diện điện thoại như cũ và giữ nguyên cuộc trò chuyện đang mở.
- Máy gập: Cài đặt, Về ứng dụng, đọc thư và soạn thư giữ nội dung ở giữa màn hình rộng thay vì kéo giãn hết cỡ.

## Mới trong 1.119
- Cài đặt > Quyền: thêm phần Sức khỏe ứng dụng gom 5 điều kiện (đọc thông báo, dịch vụ lắng nghe, đăng thông báo, chạy nền, cài cập nhật), mỗi mục báo Ổn / Cần sửa, chạm để mở đúng chỗ sửa; hàng tổng cho biết còn bao nhiêu mục cần xử lý.

## Mới trong 1.118
- Kiểm tra bản cập nhật ngay trong màn Về ứng dụng: có bản mới thì tự tải về và cài, hiện tiến trình ngay trên nút; sửa các thẻ bị lẹm (bóng đổ, khoảng cách dòng).

## Mới trong 1.117
- Về ứng dụng & Thiết bị: thu nhỏ chữ, biểu tượng và khoảng cách; nội dung tự co lại cho vừa trọn màn hình, không còn phải cuộn.

## Mới trong 1.116
- Cài đặt > Hệ thống: thêm mục "Về ứng dụng & Thiết bị" mở màn thông tin kiểu thẻ: biểu tượng, phiên bản, Android/API, nút Kiểm tra bản cập nhật, lưu trữ thông báo, ứng dụng được gom, quyền đọc thông báo, bảo mật dữ liệu, thiết bị nhận diện, dung lượng dữ liệu, nguồn cập nhật và thẻ Bản quyền & Tác giả.

## Mới trong 1.115
- Tab Ứng dụng: số tin chưa đọc chuyển sang bên trái nút thống kê (nút thống kê nằm sát dấu ›).

## Mới trong 1.114
- Tab Ứng dụng: thêm nút biểu đồ ở bên phải mỗi ứng dụng, chạm để xem phân tích tần suất hoạt động: số tin hôm nay / 7 ngày / trung bình mỗi ngày, biểu đồ 7 ngày gần nhất, biểu đồ theo giờ trong ngày, giờ cao điểm, ngày nhiều tin nhất và 5 người / nhóm nhắn nhiều nhất (chỉ tính tin đến, trong thời gian VietHub còn giữ thông báo).

## Mới trong 1.113
- Hiệu suất: danh sách chỉ vẽ lại một lần khi có nhiều thay đổi dồn dập (đồng bộ thư, nhiều thông báo liên tiếp) thay vì vẽ lại từng lần, nên cuộn và mở app mượt hơn.
- Ổn định: việc ghi kho thông báo ra đĩa không còn giữ khoá chung, nên nhận thông báo mới không bị khựng khi đang lưu; thay file an toàn hơn nếu đổi tên thất bại.
- Dựng sẵn các biểu thức tìm kiếm / chuẩn hoá chữ (không dựng lại mỗi lần gọi); đoạn trích thư chỉ xử lý phần đầu của thân thư.

## Mới trong 1.112
- Cài đặt: 4 biểu tượng ở thanh tab (Quyền, Giao diện, Tin nhắn, Hệ thống) có hoạt cảnh như thanh Tab ngoài: nền xanh tới là icon nảy to rồi co về, kèm chuyển động riêng (khiên lật + tick vẽ dần, núm thanh trượt chạy qua lại, bong bóng lắc + ba chấm, bánh răng xoay).

## Mới trong 1.111
- Tiêu đề mỗi nhóm có nền xám nhạt trong suốt, bo góc theo thẻ, tách rõ khỏi nội dung bên dưới.

## Mới trong 1.110
- Tab Mail: cuộn xuống thì ẩn nút "Chưa đọc" và "New Mail", cuộn lên hiện lại.
- Thanh Tab: hoạt cảnh biểu tượng chạy ngay khi nền xanh tới.

## Mới trong 1.109
- Thanh công cụ soạn thư / chữ ký: nút đang bật được tô nền xanh, nút màu chữ và highlight hiện màu đang dùng, bấm có hiệu ứng nhún; sửa hàng nút thứ hai bị cắt mép trên.

## Mới trong 1.108
- Thanh Tab: biểu tượng chuyển động khi bấm hoặc vuốt tới (danh sách chạy dòng, chuông lắc, phong thư mở, ô ứng dụng xoay bung).

## Mới trong 1.107
- Thanh công cụ soạn thư và chữ ký: biểu tượng B / I / U vẽ lại đúng chuẩn; thêm căn trái / giữa / phải, chọn font, màu chữ, highlight.
- Danh sách thư: thư chưa đọc tô đậm người gửi và tiêu đề; thêm một dòng nội dung, giãn dòng thoáng hơn; có kẹp giấy khi thư có tệp đính kèm.

## Mới trong 1.106
- Nhóm Mail tách 2 dòng: "Tên người · Tên Mail" và "Giao thức (POP3 / Exchange) · số mục".
- Ô tìm kiếm ở tab Mail đổi thành "Tìm kiếm Mail"; nút nổi "Mail chưa đọc" đổi thành "Chưa đọc".
- Khung danh sách bo 4 góc ở mọi tab: thẻ cuộn tới mép trên / dưới không còn bị cắt vuông.

## Mới trong 1.105
- Sửa lỗi cuộc gọi Zalo bị tách sai tên (hiện thành "[Cuộc"): bộ tách tên giờ chỉ nhận tên người thật, không nhận cụm "[Cuộc gọi ...]". Các mục đã bị đổi sai ở bản 1.104 được tự dọn lại một lần khi mở bản này.

## Mới trong 1.104
- Tên tài khoản Mail và số lượng thư ở ô Thư trở về chữ thường như cũ (bỏ tô đậm của 1.103).
- Cuộc gọi thoại và video của Zalo không còn gom chung một chỗ: nằm đúng trong cuộc hội thoại của từng người gọi (cùng chỗ với tin nhắn của họ). Cuộc gọi nhỡ hiện dòng "Cuộc gọi thoại nhỡ" / "Cuộc gọi video nhỡ" màu đỏ, tên người gọi ở danh sách cũng đỏ. Các cuộc gọi Zalo đã gom từ trước được tự chuyển về đúng người một lần khi mở bản này.

## Mới trong 1.103
- Tên của Mail được đồng bộ từ máy chủ Exchange giống cách lấy avatar: tên tài khoản hiện kèm địa chỉ (ví dụ "Trần Quốc Huy · tranquochuy1@thaco.com.vn"), tên người gửi thay cho địa chỉ email trơ trụi ở danh sách thư và màn hình đọc thư. Tên lưu trên máy, làm mới sau 7 ngày; hộp thư POP3 giữ như cũ.
- Dòng tên tài khoản và số lượng thư ở ô Thư được tô đậm.

## Mới trong 1.102
- Ảnh bên phải dòng thông báo luôn là ảnh của bài viết / nhật ký / bài đăng (kể cả khi người khác bình luận, thả cảm xúc hay đăng bài), không còn lấy avatar sang. Avatar chỉ nằm bên trái. Ứng dụng nhắn tin / mạng xã hội (Zalo, Facebook, Messenger, Telegram, SMS) không bao giờ lấy biểu tượng lớn làm ảnh bài; ảnh nào trùng avatar hoặc biểu tượng ứng dụng đều bị bỏ.
- Zalo / Facebook không kèm ảnh bài thì VietHub vẫn tự mở bài để chụp ảnh như trước.
- Ảnh bên phải đã lưu nhầm là avatar ở các bản trước được dọn một lần khi mở bản này.
- Biểu tượng tệp đính kèm khớp định dạng tệp: Excel xanh lá chữ X, Word xanh dương chữ W, PowerPoint cam chữ P, PDF đỏ, CSV, nén (zip / rar / 7z), ảnh, âm thanh, video, văn bản... Hiện ở màn hình đọc thư và màn hình soạn thư; danh sách tệp trong nội dung thư dùng biểu tượng màu tương ứng (📗 Excel, 📘 Word, 📙 PowerPoint, 📕 PDF).

## Mới trong 1.101
- Rà lại mọi ứng dụng được gom (Cuộc gọi, Tin nhắn, Facebook / Messenger, TikTok, Zalo, Telegram, các ứng dụng email):
- Avatar thật: lấy từ biểu tượng lớn, ảnh người gửi (cả tin cũ trong cuộc trò chuyện) và ảnh trong giao diện tuỳ biến của thông báo (TikTok...); bỏ qua ảnh chỉ là biểu tượng của chính ứng dụng để không nhầm với avatar.
- Hình ảnh: mọi ứng dụng đều thử lấy ít nhất một ảnh nếu thông báo có ảnh (BigPicture, ảnh gắn trong tin nhắn kể cả tin cũ, ảnh nền của thông báo đồng hồ, ảnh thu nhỏ không vuông, ảnh trong giao diện tuỳ biến), hiện ở danh sách và trong cuộc trò chuyện.

## Mới trong 1.100
- Menu email có bóng đổ và viền như thanh Tab cho dễ nhìn.
- Dòng Tới / Cc: chạm vào email chỉ mở menu; danh sách người nhận ẩn / hiện bằng nút "Hiện / Ẩn" in đậm bên phải, đổi màu theo giao diện sáng / tối.

## Mới trong 1.99
- Chạm vào email: menu "Sao chép email / Gửi thư mới" giờ là hộp nhỏ gọn hiện ngay tại chỗ chạm, không còn hộp thoại lớn che màn hình.

## Mới trong 1.98
- Thông báo TikTok có ảnh bài đăng (vẽ bằng giao diện tuỳ biến của thông báo): VietHub thử dựng khung thông báo mở rộng để lấy ảnh lớn nhất về hiển thị cùng tin.

## Mới trong 1.97
- Nhận dạng địa chỉ email trong thư: chạm vào email (người gửi, Tới, Cc, hoặc trong nội dung thư) hiện menu "Sao chép email" và "Gửi thư mới" (mở soạn thư với người nhận điền sẵn).

## Mới trong 1.96
- Màn hình đọc thư: khung nội dung thư bo tròn cho đồng bộ với đầu thư.
- Ảnh đại diện người gửi thư: tự lấy từ máy chủ Exchange nếu người đó có ảnh, hiện ở màn hình đọc thư, danh sách thư và khi trả lời. Người không có ảnh vẫn dùng avatar chữ cái. (Hộp thư POP3 không có ảnh trên máy chủ.)

## Mới trong 1.95
- Sửa lỗi chạm thông báo gom trên thanh thông báo chỉ mở VietHub: nay mở thẳng cuộc trò chuyện (hoặc ứng dụng) tương ứng, và tin đó được đánh dấu đã đọc.
- Biểu tượng VietHub trên thanh thông báo khớp với biểu tượng ứng dụng: thông báo "VietHub đang nhận thư" dùng cùng biểu tượng; icon lớn của VietHub vẽ giống icon trên màn hình chính.

## Mới trong 1.94
- Giao diện tối: nút "Mail chưa đọc" và "New Mail" cùng kiểu với thanh Tab.

## Mới trong 1.93
- Thông báo gom: mỗi dòng có icon của ứng dụng tương ứng; thông báo VietHub dùng icon giống Launcher.

## Mới trong 1.92
- Tab Mail hiện toàn bộ thư, không còn giới hạn 10 thư và nút "Xem thêm".
- Thư cuối danh sách không còn bị hai nút nổi che.

## Mới trong 1.91
- Tab Mail có huy hiệu số thư chưa đọc.
- Nút nổi "Mail chưa đọc" ở tab Mail để lọc thư chưa đọc (bấm lại để xem tất cả).

## Mới trong 1.90
- Ảnh bài đăng Zalo / Facebook: gắn đúng bài, lấy thêm ảnh thu nhỏ của thông báo.
- Tự mở bài và chụp lấy ảnh khi thông báo không kèm ảnh (cần bật Trợ năng, Android 11+). Tắt được trong Cài đặt.

## Mới trong 1.89
- Sửa lỗi thư chưa mở bị tự chuyển thành đã đọc và mất thông báo. Thư chỉ thành đã đọc khi bạn mở thư (hoặc tự bấm đánh dấu đã đọc).
- Thông báo thư được giữ lại cho tới khi đọc hết thư chưa đọc.

## Mới trong 1.88
- Nút nổi "New Mail" (nền xanh nhạt) ở tab Mail để soạn thư mới.
- Chữ ký (Cài đặt > Hộp thư > Chữ ký): dạng HTML hoặc Plain, chèn được ảnh, bật/tắt riêng cho thư mới và trả lời / chuyển tiếp.

## Mới trong 1.87
- Sửa lỗi biên dịch của tính năng đồng bộ lịch Exchange (bản 1.85 và 1.86 không build được).

## Mới trong 1.86
- Gợi ý email khi gõ Tới / Cc giống Edison Mail (hộp thư Exchange): vừa gõ vài chữ của tên là hiện gợi ý ngay từ danh bạ Exchange đã tải về, đồng thời tìm trực tiếp trong danh bạ chung của công ty (GAL) trên máy chủ. Danh bạ gợi ý tự bật, không cần cấp quyền; ghi vào danh bạ điện thoại và đồng bộ lịch vẫn là tuỳ chọn riêng (mặc định tắt).

## Mới trong 1.85
- Thanh nút nổi (Quay lại, Trả lời, Chuyển tiếp, Huỷ, Gửi): chữ luôn đậm và icon nét đậm hơn.
- Mới: Cài đặt > Hộp thư > “Danh bạ và lịch Exchange”. Đồng bộ danh bạ Exchange (dùng để gợi ý địa chỉ khi gõ Tới / Cc, tuỳ chọn ghi vào danh bạ điện thoại) và lịch Exchange (vào lịch riêng “Exchange (VietHub)” trong ứng dụng Lịch, chỉ đọc; chọn lấy 1, 3 hoặc 6 tháng sắp tới). Có nút Đồng bộ ngay và nút gỡ dữ liệu đã ghi; tự cập nhật nền cùng lúc kiểm tra thư. Chỉ đọc từ máy chủ, không sửa gì trên Exchange.

## Mới trong 1.84
- Thư mới: sửa lỗi hiện 2 thông báo (thêm dòng “Mail” của huy hiệu); nay chỉ còn thông báo thư mới (người gửi + tiêu đề). Số chưa đọc trên biểu tượng vẫn tính cả thư.
- Thông báo thư mới dùng biểu tượng phong bì (nhỏ và lớn) để dễ nhận ra là Mail.

## Mới trong 1.83
- Bật Push mail: thông báo “VietHub đang nhận thư” không còn bật lên (banner) mỗi lần mở app; thông báo chạy nền nay ở mức im lặng nhất (thu gọn, không hiện trên màn hình khóa, không biểu tượng thanh trạng thái).

## Mới trong 1.82
- Cài đặt thư và đồng bộ: chia thành các mục có tên rõ ràng “Chung (POP3 và Exchange)”, “Riêng POP3” và “Riêng Exchange” (kèm nhãn đang dùng hoặc không áp dụng cho hộp thư hiện tại); chu kỳ hỏi máy chủ chuyển sang mục riêng POP3, mục riêng Exchange giải thích cách nhận thư tức thì.
- Thư không còn hiện ở tab Tất cả và tab Ứng dụng nữa vì đã có tab Mail riêng (tab Chưa đọc vẫn tính cả thư chưa đọc).

## Mới trong 1.81
- Giữ nguyên tên tệp đính kèm khi chuyển tiếp hoặc trả lời thư: đọc đúng tên tệp có dấu do Gmail, Apple Mail, Thunderbird mã hoá (RFC 2231) thay vì rơi về tên mặc định; khi gửi đi, tên có dấu được mã hoá để Outlook/Exchange, Gmail... đều hiển thị đúng thay vì bị đổi dấu thành “_”; ảnh nhúng trong thư gốc cũng giữ tên gốc.

## Mới trong 1.80
- Exchange nhận thư tức thì: khi bật Push mail, VietHub giữ kết nối EWS streaming với máy chủ và được báo ngay khi có thư mới, tải về trong vài giây (không còn phải hỏi theo chu kỳ). Mất kết nối thì tự nối lại, cứ 5 phút kiểm tra bù một lần phòng lỡ thông báo; sai mật khẩu thì dừng để không khoá tài khoản.

## Mới trong 1.79
- Cài đặt thư: tách phần kiểm tra thư mới, đồng bộ, dạng thư, bố cục và push mail ra mục riêng “Cài đặt thư và đồng bộ” nằm ngay dưới Exchange, dùng chung cho POP3 và Exchange. Bên trong POP3 và Exchange giờ chỉ còn thông tin tài khoản và máy chủ.

## Mới trong 1.78
- Thêm hộp thư Exchange riêng của công ty (kiểu Edison Mail): Cài đặt > Tin nhắn > “Thêm hộp thư Exchange” với Email, Mật khẩu, Máy chủ, Domain, Tên đăng nhập; đồng bộ Hộp thư đến, đọc thư, trả lời và soạn thư mới qua EWS (HTTPS, đăng nhập Basic hoặc NTLMv2 có hỗ trợ Extended Protection).
- Exchange: có nút Thử kết nối, tin cậy chứng chỉ nội bộ của công ty bằng vân tay SHA-256, và tự dừng thử lại khi sai mật khẩu để không làm khoá tài khoản. VietHub chỉ đọc và gửi thư, không xoá thư trên máy chủ.
- VietHub vẫn dùng một hộp thư duy nhất: thêm Exchange sẽ thay hộp thư POP3 hiện tại (và ngược lại), các thư đã tải của hộp thư cũ được dọn đi.

## Mới trong 1.77
- Thiết kế lại độ cao thanh nút ở đáy: Quay lại / Trả lời / Chuyển tiếp (màn hình đọc thư) và Huỷ / Gửi (màn hình soạn thư) cao bằng thanh “Đọc hết / Xoá tất cả” (thanh 46dp, mỗi nút cao 38dp), thay cho kiểu thấp 36dp trước đó.

## Mới trong 1.76
- Sửa lỗi biên dịch ở gợi ý danh bạ (MailContacts) làm bản 1.75 build APK thất bại.

## Mới trong 1.75
- Thanh nút nổi ở đáy (đọc thư / soạn thư) thấp đi một nửa (khoảng 36dp): icon và nhãn xếp ngang trong một viên thuốc gọn.
- Soạn thư: ô Tới / Cc có gợi ý địa chỉ khi gõ (tìm không phân biệt dấu) từ người gửi trong hộp thư, địa chỉ đã từng gửi tới và email trong danh bạ điện thoại (hỏi quyền đọc danh bạ một lần; từ chối thì vẫn dùng hai nguồn đầu). Chọn gợi ý chỉ chèn địa chỉ; nhiều người nhận cách nhau bằng dấu phẩy.

## Mới trong 1.74
- Chuyển các nút Quay lại / Trả lời / Chuyển tiếp (màn hình đọc thư) và Huỷ / Gửi (màn hình soạn thư) xuống đáy, dạng thanh nổi giống thanh Tab: thẻ bo tròn đổ bóng, icon phẳng nét mảnh ở trên và nhãn ở dưới; Gửi là ô xanh đặc. Khi mở bàn phím ở màn hình soạn, thanh thu gọn còn icon để nhường chỗ.

## Mới trong 1.73
- Thanh nút Quay lại / Trả lời / Chuyển tiếp (màn hình đọc thư) và Huỷ / Gửi (màn hình soạn thư) làm lại cùng kiểu thanh “Đọc hết / Xoá tất cả”: thẻ trắng bo tròn cao 46dp, ô nền nhạt bo 18, icon phẳng nét mảnh như thanh Tab, hiệu ứng nảy khi bấm. Gửi là ô xanh đặc.

## Mới trong 1.72
- Đồng bộ nút trên đầu màn hình đọc thư và màn hình soạn thư: Quay lại, Huỷ, Trả lời, Chuyển tiếp, Gửi cùng dạng viên thuốc bo tròn đổ gradient bóng, chữ trắng đậm, có bóng nổi (Gửi/Trả lời xanh dương, Chuyển tiếp xanh lá, Quay lại/Huỷ xám).

## Mới trong 1.71
- Thêm nút “Chuyển tiếp” ở màn hình đọc thư: mở màn hình soạn với tiêu đề “Fwd: …”, khối “Thư được chuyển tiếp” (Từ, Ngày, Tiêu đề, Tới, Cc), tự đính kèm lại các tệp của thư gốc; ô Tới để trống để nhập người nhận.
- Đổi biểu tượng Trả lời và Chuyển tiếp sang kiểu 3D bóng (xanh dương / xanh lá), hiện thành nút có nhãn ở đầu màn hình đọc thư.

## Mới trong 1.70
- Trả lời thư có màn hình soạn riêng dạng HTML, bố cục giống thư nhận được: ô Từ / Tới / Cc / Tiêu đề, thanh định dạng (đậm, nghiêng, gạch chân, danh sách, liên kết), tự trích nội dung thư gốc (bật/tắt được), chèn ảnh vào thân thư và đính kèm nhiều tệp (tối đa 18 MB). Thư gửi đi gồm cả bản HTML lẫn bản chữ thuần.

## Mới trong 1.69
- Tab Mail mặc định chỉ hiện 10 thư gần nhất; bấm “Xem thêm” để hiện tất cả, “Thu gọn” để quay lại 10 thư. Tìm kiếm vẫn hiện mọi thư khớp.

## Mới trong 1.68
- Chạm vào một thư trong tab Mail mở thẳng màn hình đọc thư đầy đủ (kiểu Outlook), bỏ bước hộp thoại trung gian và thao tác chạm “Mở thư đầy đủ”.

## Mới trong 1.67
- Màn hình đọc thư làm lại theo kiểu Outlook trên máy tính: đầu thư có tiêu đề lớn, ảnh chữ cái người gửi, địa chỉ, ngày giờ, dòng Tới và Cc (chạm để mở rộng); tệp đính kèm là các thẻ ngay dưới đầu thư (chạm để Mở hoặc Lưu); thanh vàng báo ảnh từ web đã bị chặn kèm nút “Tải ảnh”; nút “Trả lời” ngay trong thư.
- Thân thư dàn ở bề rộng máy tính (860 px) rồi thu nhỏ vừa màn hình, nền trắng, phóng to bằng hai ngón hoặc chạm đúp. Nút “Bố cục” đổi sang chữ vừa màn hình điện thoại; nút “Dạng” đổi HTML / Plain.
- Cài đặt > Hộp thư > Đồng bộ thư: thêm “Bố cục khi xem thư” (Như Outlook PC / Vừa màn hình), mặc định Như Outlook PC.

## Mới trong 1.66
- Sửa lỗi hộp thư có 66 thư nhưng chỉ đồng bộ một phần: bản cũ đã đánh dấu “đã thấy” cả những thư chưa tải về nên không bao giờ lấy lại. Lần chạy đầu của bản này tự quét lại toàn bộ hộp thư (thư đã có được giữ nguyên), mặc định lấy tất cả thư.
- Sửa lỗi quét lại bị ghi đè khi push mail đang chạy cùng lúc với lúc bấm Lưu ở Cài đặt.
- Mỗi thư là một dòng riêng trong tab Mail (trước đây thư cùng người gửi bị gộp thành một dòng nên nhìn như thiếu thư). Thư trả lời vẫn nằm cùng dòng với thư gốc.
- Cài đặt > Hộp thư > Đồng bộ thư: thêm “Dạng thư” HTML (đầy đủ) hoặc Plain (chữ thuần, bỏ ảnh nhúng khi tự tải); khi xem thư có nút chuyển qua lại giữa HTML và Plain.
- Hiện số thư trên máy chủ và số thư đã đồng bộ về máy, kèm nút “Đồng bộ lại toàn bộ thư”.
- Mặc định mới: đồng bộ tất cả thư, giới hạn 10 MB mỗi thư.

## Mới trong 1.65
- Tab Mail: dòng đầu mỗi thư có biểu tượng thư nhỏ kèm tên tài khoản nhận thư (nhóm Mail trong tab Tất cả cũng hiện tài khoản); biểu tượng ứng dụng Mail riêng thay cho biểu tượng Android mặc định.
- Cài đặt > Hộp thư > mục “Đồng bộ thư”: chọn lấy thư cũ trong 30 ngày gần đây hoặc tất cả; chuyển sang “Tất cả” sẽ quét lại để lấy thêm thư cũ (thư đã có không bị tải lại).
- Giới hạn dung lượng mỗi thư khi đồng bộ: 2 MB, 5 MB, 10 MB hoặc tối đa (25 MB). Thư lớn hơn chỉ tải phần đầu, chạm vào thư để tải đầy đủ.
- Tuỳ chọn tự động tải toàn bộ thư và tệp đính kèm xuống máy khi đồng bộ (mở thư không cần mạng); bật sau cũng tự tải nốt các thư đã có.
- Đồng bộ nhiều thư chia theo lượt (mới nhất trước), thư chưa kịp tải sẽ được lấy tiếp ở lượt sau thay vì bị bỏ qua.

## Mới trong 1.64
- Sửa lỗi tab Mail trống dù “Thử nhận thư” báo có thư trên máy chủ: thư POP3 bị bộ lọc ứng dụng ẩn đi. Nay thư luôn hiện ở tab Mail, tab Tất cả và được tính vào số chưa đọc.
- Thư cũ hơn số ngày lưu (mặc định 30 ngày) không còn bị xoá ngay sau khi tải về.
- Dòng chú thích khi chưa có thư hiện đúng chu kỳ kiểm tra (theo push mail) và nhắc kéo xuống để làm mới.

## Mới trong 1.63
- Kéo xuống để làm mới ở mọi tab. Tab Mail kéo xuống là kiểm tra hộp thư ngay và báo lỗi nếu có; các tab khác đối chiếu lại với thanh thông báo thật, vẽ lại danh sách và kiểm tra thư ngầm.
- Hộp thư: thêm cài đặt gửi thư (SMTP) cho phép trả lời thư ngay trong VietHub: máy chủ, cổng, SSL/TLS hoặc STARTTLS, dùng chung hoặc riêng tên đăng nhập và mật khẩu, địa chỉ người gửi, có nút “Thử gửi thư”. Thư đã nhận từ bản 1.62 chưa có địa chỉ người gửi để trả lời; chỉ thư tải về từ bản này trở đi mới trả lời được.
- Push mail: dịch vụ nền hỏi máy chủ mỗi 1, 2 hoặc 5 phút và báo ngay khi có thư mới (có thể tắt phần báo). POP3 không có cơ chế máy chủ tự đẩy thư nên đây là cách gần nhất; tốn pin hơn chế độ thường.
- Tải toàn bộ thư: chạm vào thư (hoặc “Mở thư đầy đủ”) để tải bản đầy đủ về máy và xem dạng HTML, ảnh nhúng hiện sẵn, ảnh từ web chỉ tải khi bạn bấm nút (chống theo dõi), tệp đính kèm có nút Mở và Lưu. Thư đã tải xem lại được khi không có mạng. Thư lớn hơn 25 MB không tải được.

## Mới trong 1.62
- Hộp thư POP3 tích hợp (thay tab Ghim bằng tab Mail): nhập máy chủ, cổng, bảo mật, email, mật khẩu ở Cài đặt > Tin nhắn > Hộp thư (POP3), có nút “Thử kết nối”. VietHub tự tải thư mới (mỗi 15 / 30 / 60 phút hoặc khi mở app) và đưa vào tab Mail: mỗi người gửi một cuộc, avatar chữ cái đầu, chạm để đọc cả thư, nút tải về tên tệp đính kèm hiện ở cuối thư.
- Chỉ đọc: không bao giờ xoá thư trên máy chủ. Lần đầu chỉ lấy 15 thư mới nhất và để ở trạng thái đã đọc. Mật khẩu mã hoá bằng Android Keystore, kết nối bắt buộc TLS và kiểm tra tên máy chủ. Chưa có trả lời và chưa mở tệp đính kèm (cần SMTP, làm ở bản sau).
- Tab Ghim đã bỏ: mục và ứng dụng đã ghim vẫn nằm trên cùng trong “Tất cả”, giữ lâu để ghim / bỏ ghim như cũ.

## Mới trong 1.61
- Mỗi ứng dụng hiện sẵn ít hay nhiều cuộc trò chuyện tuỳ tin mới: có nhiều hơn 3 cuộc có tin mới thì hiện toàn bộ các cuộc có tin mới và ẩn cuộc cũ; có từ 3 cuộc mới trở xuống thì hiện tối đa 3 cuộc (ưu tiên cuộc có tin mới, bù bằng cuộc gần nhất); không có tin mới thì chỉ hiện 3 cuộc gần nhất. Phần ẩn nằm sau “Xem thêm N mục”.
- Bài nhật ký Zalo có ảnh: thông báo của Zalo không kèm ảnh nên trong cuộc hội thoại hiện thẻ “🖼 5 ảnh · mở Zalo để xem” (đọc số ảnh từ câu thông báo), chạm để mở bài. Cuộc “Tên - Đã đăng nhật ký” có thêm nút “Mở bài” mở đúng bài mới nhất qua liên kết gốc của thông báo. Liên kết mất khi khởi động lại máy hoặc Zalo huỷ thông báo gốc, lúc đó chỉ mở được Zalo.

## Mới trong 1.60
- Sửa dòng “Tên - Đã đăng nhật ký” của Zalo hiện logo Zalo thay cho avatar: thông báo nhật ký chỉ kèm biểu tượng Zalo chứ không kèm avatar người đăng. Nay dòng này mượn avatar của cuộc chat cùng tên (nếu đã có), không thì hiện hình người chung.

## Mới trong 1.59
- Avatar cho mọi ứng dụng, tất cả cùng một ô tròn 40dp. Có avatar thật trong thông báo thì hiện avatar; không có thì ứng dụng nhắn tin (Zalo, Facebook / Messenger, Telegram, WhatsApp, Viber, SMS) hiện hình người chung, ứng dụng khác hiện biểu tượng ứng dụng trong vòng tròn.
- Sửa avatar Zalo bị nhỏ và vuông: Zalo gửi avatar kèm viền trong suốt / trắng rất rộng nên khi bo tròn trông như ảnh vuông nhỏ lọt thỏm giữa vòng tròn. VietHub nay cắt bỏ viền đó rồi mới cắt vuông và bo tròn. Avatar lưu từ bản trước được bỏ để tải lại cho đúng, nên avatar hiện lại sau khi có thông báo mới của từng cuộc trò chuyện.

## Mới trong 1.58
- Avatar: cuộc trò chuyện Zalo, Messenger, Facebook mà thông báo không kèm avatar nay hiện hình người chung (nền tròn xám nhạt, bóng người trắng; chế độ tối đổi sang xám đậm) thay vì để trống. Mọi avatar, thật hay chung, cùng một ô tròn 40dp nên các dòng thẳng hàng với nhau và với chữ.

## Mới trong 1.57
- Ảnh đại diện (avatar) cho Zalo, Messenger và Facebook: VietHub lấy avatar người gửi / nhóm từ chính thông báo gốc (biểu tượng lớn hoặc ảnh người gửi) và hiện hình tròn ở đầu mỗi cuộc trò chuyện. Ở dạng danh sách riêng từng ứng dụng, avatar thay cho biểu tượng ứng dụng; cuộc nào thông báo không kèm avatar thì giữ như cũ. Không hiện avatar cho các nhóm gộp nhiều người của nhật ký Zalo (“Zalo - Bày tỏ cảm xúc”, “Bình Luận bài viết”, “Nhắc đến/Gắn thẻ”). Avatar chỉ xuất hiện sau khi có thông báo mới của cuộc trò chuyện đó. Tắt / bật ở Cài đặt > Hiển thị > “Hiện ảnh đại diện”.

## Mới trong 1.56
- Zalo: bài đăng nhật ký mới nay hiện tên cuộc trò chuyện là “Tên - Đã đăng nhật ký” (thay cho “Tên · Nhật ký”). Các cuộc trò chuyện cũ được đổi sang tên mới khi có thông báo mới hoặc khi chạy “Tách nhật ký Zalo cũ theo tên”.

## Mới trong 1.55
- Zalo: thông báo nhật ký chia làm 4 nhóm. “Zalo - Bày tỏ cảm xúc” (thích, thả tim, bày tỏ cảm xúc, gộp chung), “Zalo - Bình Luận bài viết” (bình luận và trả lời bình luận, gộp chung), “Zalo - Nhắc đến/Gắn thẻ” (nhắc đến, gắn thẻ, nhóm riêng), và “Tên - Đã đăng nhật ký” (bài đăng mới, mỗi người một cuộc trò chuyện “Tên - Đã đăng nhật ký”). Mẫu câu lạ, hoặc câu nhiều người (“A và 3 người khác...”) mà không phân loại được vẫn nằm ở nhóm “Zalo” như cũ.
- Bấm từng thông báo lẻ trong nhóm (Bình Luận và các nhóm khác) sẽ mở đúng bài qua liên kết gốc của Zalo. Mỗi thông báo có chỗ nhớ liên kết riêng nên bình luận không bị lượt thả tim đẩy mất. Liên kết mất khi khởi động lại máy hoặc Zalo huỷ thông báo gốc, lúc đó chỉ mở được Zalo; việc có vào đúng bài hay không còn tuỳ Zalo.
- “Tách nhật ký Zalo cũ theo tên” (Cài đặt > Dữ liệu) nay chia lại tin cũ theo 4 nhóm mới, tự sao lưu items.json.bak trước và giữ trạng thái đã đọc. Ghim của các cuộc “Tên - Đã đăng nhật ký” cũ có thể mất ở phần tin chuyển sang nhóm chung.

## Mới trong 1.54
- Zalo: thông báo nhật ký (ai đó đăng bài, bình luận, thích...) trước đây gom hết vào một cuộc trò chuyện tên “Zalo”. Nay tách theo tên người, mỗi người một cuộc trò chuyện tên “Tên - Đã đăng nhật ký” (không lẫn với chat thường của người đó). Câu có nhiều người (“A và 3 người khác...”) hoặc mẫu lạ vẫn nằm ở “Zalo”.
- Thêm Cài đặt > Dữ liệu > “Tách nhật ký Zalo cũ theo tên”: chạy một lần để tách các thông báo nhật ký đã lưu; tự sao lưu items.json.bak trước, ghim và đã đọc giữ nguyên.

## Mới trong 1.53
- Giao diện tối: thanh tab (màn chính và Cài đặt) có thêm viền trắng nhẹ để dễ nhìn hơn.

## Mới trong 1.52
- Bỏ hoàn toàn Liquid Glass: thanh tab (màn chính và Cài đặt) dùng lại nền thẻ nổi bo tròn thông thường, ô đang chọn là nền xanh nhạt; xoá toàn bộ tuỳ chỉnh Liquid Glass trong Cài đặt > Giao diện. Giữ biểu tượng viền mảnh, thanh tab Cài đặt ở đáy, và hiệu ứng ô xanh trượt nảy.

## Mới trong 1.51
- Thanh “Đọc hết / Xoá tất cả” trở về giao diện cũ (thẻ nổi bo tròn, mỗi nút nền màu nhạt, Xoá tất cả đỏ đặc khi chờ xác nhận), không dùng Liquid Glass; vẫn cao bằng ô tìm kiếm. Các thanh trượt kính lỏng trong Cài đặt chỉ còn áp dụng cho thanh tab.

## Mới trong 1.50
- Giao diện tối: thanh tab và thanh “Đọc hết / Xoá tất cả” dùng nền kính sáng hơn nền app, viền sáng rõ hơn, chữ và biểu tượng sáng hơn (xanh nhạt, đỏ nhạt) nên dễ nhìn.
- Cài đặt > Giao diện > “Kính lỏng”: thêm 6 thanh trượt chỉnh tay (độ đặc, độ bóng, viền sáng, bóng đổ, độ đậm và độ nảy của giọt kính xanh) và nút “Đặt lại”; thanh tab ở đáy đổi theo ngay khi kéo, màn chính áp dụng khi quay lại.

## Mới trong 1.49
- Cài đặt: thanh tab (Quyền / Giao diện / Tin nhắn / Hệ thống) chuyển xuống đáy màn hình, kiểu kính lỏng nổi giống màn chính: biểu tượng viền + chữ, giọt kính xanh trượt nảy theo trang, nội dung cuộn được dưới thanh kính.

## Mới trong 1.48
- Giọt kính xanh trên thanh tab di chuyển kiểu lò xo: vọt quá ô đích một chút rồi nảy về, giữa đường giãn dài ra như giọt nước, giống thanh tab trong video.

## Mới trong 1.47
- Thanh “Đọc hết / Xoá tất cả” có chiều cao bằng đúng ô tìm kiếm (biểu tượng và chữ nằm cùng một hàng) và thẳng lề với ô tìm kiếm.
- Thanh tab và thanh “Đọc hết / Xoá tất cả”: nền kính đặc hơn, ít trong suốt hơn; tăng hiệu ứng kính lỏng (vệt sáng phía trên, ánh sáng viền đáy, viền sáng dày hơn); bỏ viền đen và làm bóng đổ nhẹ hơn.

## Mới trong 1.46
- Thiết kế lại thanh tab (Tất cả / Chưa đọc / Ghim / Ứng dụng) theo thanh tab của VietKey: thanh kính mờ bo tròn hết cỡ, biểu tượng dạng viền mảnh, ô đang chọn là “giọt kính” xanh mềm, rìa nhoè dần, chữ xanh đậm.
- Thanh “Đọc hết / Xoá tất cả” cùng phong cách: thanh kính bo tròn, biểu tượng trên – chữ dưới, nút Đọc hết là giọt kính xanh, Xoá tất cả là giọt kính đỏ (đậm lên khi chờ bấm lần hai).

## Mới trong 1.45
- Thanh tab 4 chức năng (Tất cả / Chưa đọc / Ghim / Ứng dụng) và thanh “Đọc hết / Xoá tất cả” chuyển sang phong cách Liquid Glass: kính mờ trong, vệt phản chiếu sáng ở nửa trên, bóng nhẹ ở đáy và viền sáng chạy chéo. Ô đang chọn của thanh tab, nút Đọc hết (kính xanh) và Xoá tất cả (kính đỏ, đậm lên khi chờ xác nhận) cũng là kính màu. Có bản sáng và tối.

## Mới trong 1.44
- Nút cập nhật ở góc phải đầu màn hình chạy đủ chu trình như VietKey: “Cập nhật · build N” → “Đang tải · N%” → “Đang cài · chờ một chút / N%” → “Phiên bản mới nhất”. Mọi trạng thái cùng một viên thuốc, bề rộng cố định nên không giật khi % đổi.
- Khi đã là bản mới nhất, nút thành viên thuốc xám mờ có dấu ✓ và chữ “Phiên bản / mới nhất”; chạm để kiểm tra lại.

## Mới trong 1.43
- Sửa lỗi nút “Cập nhật” phình to che kín màn hình khi bắt đầu tải / cài: tiến độ giờ vẽ ngay trong nền viên thuốc nên nút luôn giữ kích thước gọn ở góc trên.
- Khi bấm Huỷ ở hộp thoại xác nhận của Android, app báo gọn “Đã huỷ cập nhật” và trả nút về “Cập nhật” để thử lại, thay cho dòng lỗi tiếng Anh INSTALL_FAILED_ABORTED.

## Mới trong 1.42
- Sửa lỗi biên dịch ở nút “Cập nhật” kiểu VietKey (bản 1.41 chưa build được).

## Mới trong 1.41
- Nút “Cập nhật” ở đầu màn hình đổi sang kiểu của VietKey: viên thuốc xanh gradient, ô tròn mờ chứa biểu tượng ↑ / ↓ / …, tiêu đề đậm và dòng phụ nhỏ (“build N”, “N%”); nhấp nhô khi có bản mới, có vệt sáng chạy theo tiến độ khi tải / cài. Khi đã là bản mới nhất vẫn chỉ hiện dòng chữ xám mờ, chạm để kiểm tra.

## Mới trong 1.40
- Thiết kế lại danh sách thông báo cho ăn khớp tổng thể: mỗi ứng dụng (Zalo, Messenger, Email...) là một thẻ nổi trắng bo 24, cùng phong cách thanh “Đọc hết / Xoá tất cả” và thanh tab; giữa các thẻ là nền xám. Tiêu đề nhóm cùng nền trắng với thẻ (bỏ nền xám và góc vuông), dòng đầu / cuối thẻ bo theo thẻ, hiệu ứng chạm nằm gọn trong góc bo. Ô tìm kiếm thành viên thuốc trắng nổi. Tab Ứng dụng cũng là một thẻ.
- Biểu tượng “trả lời” 3D mới thay cho ký tự ↩: ô xanh bóng có viền sáng và đổ bóng, mũi tên cong trắng nổi khối, đứng trước giờ ở mỗi dòng có thể trả lời.
- Cài đặt chia 4 tab Quyền / Giao diện / Tin nhắn / Hệ thống, nội dung trượt ngang theo ngón tay (vuốt hoặc chạm tên tab; viên xanh trượt cùng tiến độ). Thẻ logo, tên, phiên bản và tác giả thu nhỏ, cố định ở trên cùng, không thuộc tab nào và không trượt.

## Mới trong 1.39
- Cập nhật chỉ chạy trong nút: bỏ hẳn hộp thoại tải riêng ở màn Cài đặt, và yêu cầu Android 12+ cài bản mới không hiện cửa sổ xác nhận của hệ thống khi điều kiện cho phép (VietHub đã tự cài các bản trước), nên % tải và % cài đặt chỉ chạy ngay trên nút Cập nhật.

## Mới trong 1.38
- Hai nút “Đọc hết” và “Xoá tất cả” thiết kế lại cùng phong cách thanh tab: thẻ nổi bo tròn, mỗi ô có biểu tượng + chữ trên nền màu nhạt, chạm có hiệu ứng nảy. Xoá tất cả vẫn bấm 2 lần: lần đầu ô chuyển đỏ “Xoá N tin?”.
- Sửa tab Ghim trống dù đã ghim ứng dụng (như Zalo): tab Ghim giờ hiện cả thông báo đã ghim lẫn mọi thông báo của ứng dụng đã ghim.

## Mới trong 1.37
- Nút cập nhật nhỏ gọn hơn và bỏ số phiên bản (chỉ còn “⬆ Cập nhật”). Chạm là tải ngay, không hiện hộp thoại: tiến trình “Đang tải N%” rồi “Đang cài N%” chạy gọn trong khuôn nút, không bung ra cửa sổ riêng. Cài đặt > “Kiểm tra cập nhật” giờ đưa về màn hình chính và chạy ngay trên nút này.

## Mới trong 1.36
- Thanh tab 4 nút và nội dung trượt ngang đồng bộ kiểu ViewPager: khi vuốt hoặc chạm đổi tab, trang hiện tại và trang kế nằm cạnh nhau, cùng trượt theo ngón tay (có khe giữa hai trang); nền xanh, màu và độ phóng biểu tượng của thanh tab chạy cùng tiến độ với nội dung. Thả tay đủ đà thì trượt hết sang trang kế, chưa đủ thì cả hai bật về chỗ cũ (giữ nguyên vị trí cuộn).

## Mới trong 1.35
- Hiệu ứng trượt ngang mượt: vuốt trong danh sách thì nội dung đi theo ngón tay, thả ra trượt sang tab kế (hoặc bật về nếu chưa đủ đà); chạm tab hoặc chạm một ứng dụng cũng trượt vào / ra. Nền xanh của thanh tab trượt theo tab đang chọn, biểu tượng đổi màu và phóng nhẹ.
- Nút cập nhật mới ở đầu màn hình: đang dùng bản mới nhất thì hiện chữ mờ “Phiên bản mới nhất”, chạm để kiểm tra (chữ nhấp nháy khi đang kiểm tra). Có bản mới thì chuyển thành nút xanh “⬆ Cập nhật” bật ra và nhịp nhẹ; chạm để xem ghi chú rồi cập nhật ngay trên nút: thanh xanh chạy theo “Đang tải N%”, sau đó thanh xanh dương “Đang cài đặt N%” (số % do hệ thống báo).
- Đổi biểu tượng bánh răng sang kiểu 3D kim loại có đổ bóng; chạm vào thì bánh răng xoay rồi mở Cài đặt.

## Mới trong 1.34
- Giao diện mới: thay hàng chip lọc bằng thanh tab nổi ở đáy màn hình (Tất cả, Chưa đọc, Ghim, Ứng dụng), mỗi tab có biểu tượng và chữ, tab đang chọn nền xanh nhạt; tab Chưa đọc có huy hiệu số tin chưa đọc.
- Vuốt trái / phải trong danh sách để đổi tab. Đang xem một ứng dụng thì vuốt phải để quay về danh sách ứng dụng.
- Tab Ứng dụng: liệt kê mọi ứng dụng kèm logo và huy hiệu số tin chưa đọc; chạm một ứng dụng để xem thông báo của ứng dụng đó, giữ lâu để ghim / đọc hết / xoá / loại trừ. Tab Ghim luôn hiện (trống thì báo chưa có tin ghim).

## Mới trong 1.33
- Gom thông báo của VietHub trên thanh thông báo Android thành một cụm “VietHub · N tin chưa đọc” ở mức thấp nhất: không biểu tượng trên thanh trạng thái, không kêu, chỉ nằm gọn ở cuối khung thông báo; mỗi dòng con chỉ ghi tên ứng dụng và người gửi nên không lặp với thông báo gốc. Thông báo của các ứng dụng khác không bị đụng tới. Số trên biểu tượng vẫn đếm theo số tin chưa đọc.

## Mới trong 1.32
- Loại trừ ứng dụng: giữ lâu tên ứng dụng (hoặc một cuộc trò chuyện) > “Loại trừ ứng dụng” để ngừng nhận thông báo của ứng dụng đó, giống tuỳ chọn Ghim. Thông báo đã gom được ẩn (không xoá) và không tính vào số chưa đọc. Nhận lại ở Cài đặt > “Ứng dụng đã loại trừ”.

## Mới trong 1.31
- Nút “⬆ Cập nhật” màu xanh lá nổi bật cạnh bánh răng ở màn hình chính, chỉ hiện khi phát hiện có bản mới (kèm số phiên bản). Chạm vào là hiện ghi chú và cài ngay, không cần vào Cài đặt; cài xong nút tự ẩn.

## Mới trong 1.30
- Sửa số tin chưa đọc trên biểu tượng ngoài màn hình hiện thiếu (chỉ hiện 1 dù có nhiều tin): nhiều launcher bỏ qua “số” mà chỉ đếm số thông báo của ứng dụng, nên VietHub giờ đăng một thông báo yên lặng cho mỗi tin chưa đọc (tối đa 30). Số này luôn khớp với số “chưa đọc” trong app và về 0 khi đọc hết. Tắt được ở Cài đặt > “Hiện số chưa đọc trên biểu tượng”.

## Mới trong 1.29
- Samsung: cuộc gọi nhỡ chỉ hiện một dòng “nhỡ”. Khi có cuộc gọi nhỡ của một người, VietHub tự xoá thông báo “cuộc gọi đến / đang đổ chuông” trước đó của cùng người (so theo số hoặc tên, trong 10 phút), không báo trùng nữa.
- Honor: nhận diện cuộc gọi nhỡ rộng hơn (“1 cuộc gọi nhỡ”, “Nhỡ cuộc gọi”, “Missed call”...) nên nút “📞 Gọi lại” hiện đúng; tin của ứng dụng gọi điện có số điện thoại cũng có nút gọi lại (quay số bằng số trong thông báo).

## Mới trong 1.28
- Giữ lại tin bị thu hồi: khi người gửi thu hồi một tin (Zalo, Messenger...), VietHub vẫn giữ nội dung đã nhận và ghi chú “🚫 Người gửi đã thu hồi tin này” dưới tin đó, thay vì để thông báo “đã thu hồi” thay chỗ. Tắt được ở Cài đặt > Tuỳ chọn > “Giữ tin bị thu hồi”.

## Mới trong 1.27
- Nút nhanh dưới tin nhắn: VietHub tự nhận số điện thoại, đường link, email, mã OTP và địa chỉ trong tin đến. Chạm để gọi / mở link / soạn email / chép mã / mở bản đồ; giữ lâu để chép. Tắt được ở Cài đặt > Tuỳ chọn > “Nút nhanh dưới tin nhắn”.

## Mới trong 1.26
- Thông báo đã đọc ở ứng dụng chính mà VietHub không còn liên kết để mở/trả lời trực tiếp: nút “Mở ứng dụng” (và “Chép & mở”) giờ mở lại đúng ứng dụng đó rồi tự bấm vào đúng cuộc trò chuyện theo tên (cần bật Trợ năng của VietHub; không bật thì chỉ mở ứng dụng như trước).

## Mới trong 1.25
- Ứng dụng email (Gmail, Outlook, Edison Mail...) chỉ báo thư mới: bỏ các thông báo “Đã gửi”, “Đã gửi thành công”, “Đang gửi”, gửi lỗi và thông báo trạng thái. Chỉ loại khi cả câu trùng nên thư thật có tiêu đề tương tự vẫn được giữ.

## Mới trong 1.24
- Thêm ứng dụng email Edison Mail (com.easilydo.mail) vào danh sách ứng dụng được gom.
- Nút “Xoá tất cả” có rung phản hồi: rung nhẹ khi bấm lần 1 (chờ xác nhận), rung đôi khi xoá thật.

## Mới trong 1.23
- Nút “Đọc hết” được làm lại: chỉ đánh dấu đúng các tin đang hiện (theo ứng dụng / bộ lọc / tìm kiếm), báo số tin đã đọc, mờ đi khi không còn tin chưa đọc.
- Thêm nút “Xoá tất cả” (bấm 2 lần để xác nhận: lần đầu nút đổi sang đỏ “Bấm lại để xoá N tin”, tự huỷ sau 3 giây). Giữ lại các mục đã ghim.
- Hai nút nằm thành một hàng bo tròn ngay dưới tiêu đề, đồng bộ màu với giao diện sáng / tối.

## Mới trong 1.22
- Honor / Huawei (MagicOS): nhận thêm ứng dụng gọi điện và tin nhắn có tên gói com.hihonor.* hoặc *.contacts.

## Mới trong 1.21
- Cuộc gọi: nhận thông báo cuộc gọi / cuộc gọi nhỡ của mọi hãng máy (theo loại thông báo call / missed_call và từ khoá dialer, incallui, telecom... trong tên gói), tự nhớ ứng dụng gọi điện của máy bạn. Chẩn đoán cũng ghi thông báo của ứng dụng gọi điện.

## Mới trong 1.20
- Khung hội thoại cập nhật theo thời gian thực: đang mở mà có tin mới (hoặc ảnh, tin bạn trả lời ở ứng dụng gốc) thì tự hiện thêm và cuộn xuống tin mới nhất, tự đánh dấu đã đọc.
- Trả lời nhất quán hơn: bấm Gửi luôn thử trả lời trực tiếp trước (kể cả khi lúc mở chưa có nút trả lời nhưng thông báo mới vừa tới), chỉ khi không được mới chuyển sang Chép & mở. Nhãn nút và ghi chú tự đổi theo khả năng thực tế.

## Mới trong 1.19
- Zalo: thông báo ảnh chỉ có chữ “[Hình ảnh]” (Zalo không kèm ảnh) nên VietHub hiện “🖼 Hình ảnh (mở Zalo để xem ảnh)”; dùng nút “Mở ứng dụng” để xem ảnh trong Zalo.

## Mới trong 1.18
- Chẩn đoán: ghi đầy đủ hơn các trường riêng của ứng dụng (ví dụ danh sách tin Zalo có thông tin ảnh) để tìm cách hiện ảnh Zalo và nội dung bình luận Facebook.

## Mới trong 1.17
- Gửi ảnh: khung trả lời có nút 🖼. Chọn ảnh trong máy, VietHub mở màn Chia sẻ của ứng dụng gốc (Zalo, Messenger, Telegram...) để bạn chọn người nhận và gửi (thông báo chỉ cho trả lời bằng chữ nên không gửi thẳng ảnh được).

## Mới trong 1.16
- Sửa Cài đặt: “Giữ VietHub chạy nền” và “Vì sao có thông báo nội dung nhạy cảm bị ẩn?” hiện nhãn trạng thái “Đã bật / Chưa bật” (kiểm tra thật trên máy, không phải công tắc) thay cho công tắc; chạm hàng để mở nơi chỉnh hoặc xem giải thích.

## Mới trong 1.15
- Cài đặt: “Giữ VietHub chạy nền” và “Vì sao có thông báo nội dung nhạy cảm bị ẩn?” có công tắc hiện trạng thái thật (bật / tắt) và dòng giải thích đi kèm; chạm hàng để mở nơi chỉnh hoặc xem giải thích. Trạng thái tự cập nhật khi quay lại màn Cài đặt.

## Mới trong 1.14
- Danh sách sát lề trái: bỏ khoảng trống bên trái, chữ bắt đầu ngay sau chấm chưa đọc; mỗi cuộc trò chuyện chỉ hiện 1 dòng nội dung, chạm để mở và đọc đầy đủ.
- Khung trả lời tự đẩy lên trên bàn phím: khi bàn phím mở, cả khung (ô nhập, các nút) nằm trên bàn phím, phần hội thoại tự thu nhỏ và cuộn tới tin mới nhất, không bị bàn phím đè. Chạm vùng trống phía trên để đóng.

## Mới trong 1.13
- Tạm thời bỏ tính năng bật thông báo cho tất cả ứng dụng: bỏ màn “Chọn ứng dụng gom thông báo”, bỏ bước chọn ứng dụng khi cài lần đầu và mục “Ngừng gom”.
- Chỉ gom thông báo của các ứng dụng cơ bản: Cuộc gọi, Tin nhắn; Facebook, TikTok; Zalo, Messenger, Telegram; các ứng dụng Email (Gmail, Outlook, Yahoo Mail... và mọi thông báo loại email). Danh sách này hiện ở Cài đặt > Ứng dụng được gom.
- Thông báo đã lưu của các ứng dụng khác không còn hiện trong danh sách và số tin chưa đọc (không bị xoá, vẫn có trong sao lưu).

## Mới trong 1.12
- Nhận diện cuộc gọi: thông báo cuộc gọi nhỡ / cuộc gọi đến của điện thoại, Zalo, Messenger, Telegram... hiện với biểu tượng 📞 (đỏ nếu nhỡ) ở danh sách và giữa khung chat. Cuộc gọi đang đổ chuông trước đây bị bỏ qua nay cũng được ghi lại.
- Nút “📞 Gọi lại” trong cuộc trò chuyện có cuộc gọi: bấm nút “Gọi lại” của ứng dụng gốc nếu có, không thì quay số theo số trong thông báo, không có số thì mở đúng cuộc trò chuyện.

## Mới trong 1.11
- Cài đặt lần đầu: VietHub yêu cầu chọn ứng dụng nào được nhận thông báo (mặc định chưa gom ứng dụng nào cho tới khi bạn chọn xong). Người đang dùng bản cũ không bị hỏi lại. Đổi lại bất cứ lúc nào ở Cài đặt > Chọn ứng dụng gom thông báo.

## Mới trong 1.10
- Sửa khung trả lời: khi bàn phím mở, khung chat tự thu nhỏ để ô nhập tin và các nút (Gửi, Mở ứng dụng, Ghim, Xoá) luôn hiện, không bị bàn phím che.

## Mới trong 1.9
- Zalo / Messenger / Telegram: thông báo dạng cuộc trò chuyện được tách thành từng tin theo giờ gửi thật (kể cả tin bạn đã trả lời), cuộc trò chuyện trong VietHub khớp thứ tự trong ứng dụng; ảnh gắn theo từng tin được lưu vào đúng tin.
- Facebook: thông báo không có nội dung chính sẽ lấy dòng phụ, dòng tóm tắt hoặc ticker để hiện nội dung.
- Thêm “Chẩn đoán Facebook / Zalo” trong Cài đặt: ghi cấu trúc thông báo thật của hai ứng dụng này (có nội dung, ảnh hay không và vì sao) để chỉnh tiếp cho đúng.

## Mới trong 1.8
- Đồng bộ đã đọc theo thời gian thực với mọi ứng dụng: khi bạn đọc tin ở laptop, ở ứng dụng chính chủ hoặc trên đồng hồ và thông báo gốc tự biến mất, tin trong VietHub cũng thành đã đọc ngay. VietHub còn tự đối chiếu với thanh thông báo khi mở app hoặc khi kết nối lại. Bật / tắt ở Cài đặt > Đồng bộ đã đọc theo thời gian thực.
- Hiện hình ảnh theo từng ứng dụng: ảnh bài đăng (Facebook...) và ảnh trong tin nhắn hiện thành ảnh nhỏ ở danh sách, ảnh lớn trong cuộc trò chuyện, chạm để xem toàn màn hình. Ảnh lưu trên máy, có trong sao lưu.
- Facebook trả lời trực tiếp: nhận diện thêm nút trả lời của Facebook / Messenger; với ứng dụng không có nút trả lời, bật “Trả lời tự động (Trợ năng)” để bấm Gửi trong VietHub là tự mở đúng cuộc trò chuyện, điền và gửi giúp. Không bật thì vẫn dùng “Chép & mở”.
- Cài đặt thêm lối tắt “Giữ VietHub chạy nền” (tắt tối ưu pin) để thông báo không bị hệ thống tắt ngầm.

## Mới trong 1.7
- Mở đúng cuộc trò chuyện: VietHub nhớ liên kết theo từng cuộc trò chuyện (không chỉ theo từng thông báo) và hỏi thẳng thông báo đang hiện trên máy để lấy liên kết còn mới; nếu không còn liên kết thì báo rõ lý do thay vì lặng lẽ chỉ mở ứng dụng.
- Trả lời cho mọi ứng dụng: ứng dụng có nút trả lời (kể cả nút dành cho đồng hồ) thì gửi thẳng; ứng dụng không có thì soạn trong VietHub, bấm “Chép & mở” để chép tin và mở đúng cuộc trò chuyện rồi dán.
- Hiện số tin chưa đọc trên biểu tượng VietHub ngoài màn hình (bật / tắt trong Cài đặt; Android 13+ sẽ xin quyền thông báo một lần).

## Mới trong 1.6
- Gom theo đối tượng: các tin nhắn, thông báo từ cùng một người / nhóm trong cùng ứng dụng gộp thành MỘT dòng (hiện tin mới nhất và số tin chưa đọc). Chạm vào để xem toàn bộ cuộc trò chuyện theo thứ tự thời gian, tin đến bên trái, tin bạn trả lời bên phải.
- Hiện cả tin trả lời: tin gửi từ VietHub được lưu vào đúng cuộc trò chuyện; tin bạn trả lời ở ứng dụng gốc cũng được nhận vào khi ứng dụng đó đưa tin của bạn vào thông báo. Trả lời xong khung chat vẫn mở để nhắn tiếp.
- Logo VietHub và tên tác giả hiện ngay ở màn hình chính; bỏ liên kết GitHub trong thẻ giới thiệu ở Cài đặt.

## Mới trong 1.5
- Ghim ứng dụng: giữ lâu tên ứng dụng (hoặc một thông báo) để ghim cả ứng dụng, nhóm được ghim luôn nằm trên cùng và có biểu tượng 📌.
- Giải thích “nội dung nhạy cảm bị ẩn”: do Android 15+ ẩn mã OTP khỏi ứng dụng đọc thông báo. Thông báo bị ẩn có ghi chú chạm để xem lý do và cách xử lý; thêm mục giải thích trong Cài đặt.
- Cài đặt có thẻ giới thiệu: logo, tên, phiên bản, tác giả HuyArs và liên kết GitHub.

## Mới trong 1.4
- Gom thông báo theo ứng dụng: mỗi ứng dụng một nhóm với tên ứng dụng nổi bật (biểu tượng, số thông báo, huy hiệu chưa đọc), thông báo nằm bên dưới, mới nhất ở trên cùng. Chạm tên ứng dụng để thu gọn / mở rộng, mỗi nhóm hiện sẵn 3 thông báo mới nhất kèm nút “Xem thêm”, giữ lâu tên ứng dụng để đọc hết / xoá cả nhóm / ngừng gom. Tắt được ở Cài đặt > Gom theo ứng dụng.
- Đọc toàn bộ nội dung thông báo: lấy cả cuộc trò chuyện (Zalo, Messenger, Telegram...), danh sách dòng (email) và văn bản dài; màn chi tiết cuộn được, chọn và sao chép được.
- Trả lời: dòng nào trả lời nhanh được có dấu ↩; màn chi tiết luôn nói rõ khi không trả lời nhanh được và vì sao.

## Mới trong 1.3
- Đổi logo ứng dụng sang phong cách hiện đại: nền chuyển màu chàm - xanh dương - xanh ngọc, chồng thẻ thông báo trắng kèm chấm đỏ; có bản biểu tượng đơn sắc (themed icon) cho Android 13+.

## Mới trong 1.2
- Chọn ứng dụng để gom thông báo: màn mới liệt kê mọi ứng dụng đã cài (có biểu tượng, ô tìm kiếm, Bật / Tắt tất cả), hai chế độ “Tất cả ứng dụng” và “Chỉ ứng dụng chọn”.
- Cập nhật OTA từ GitHub Releases (loveuhp/VietHub): Cài đặt > Cập nhật có Kiểm tra cập nhật, tải kèm tiến độ, cài đè bằng trình cài đặt của Android; tự kiểm tra nền khi mở app (tắt được).
- Thêm quyền INTERNET và REQUEST_INSTALL_PACKAGES, chỉ dùng cho cập nhật OTA.

## Mới trong 1.1
- Bản đầu tiên: gom thông báo, lọc, tìm kiếm, ghim, trả lời nhanh, sao lưu / khôi phục.
